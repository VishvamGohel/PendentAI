package com.pendentai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pendentai.data.local.ActionRequestEntity
import com.pendentai.data.local.AuditLogEntity
import com.pendentai.data.local.CalendarLinkEntity
import com.pendentai.data.local.NoteEntity
import com.pendentai.data.local.PendentDatabase
import com.pendentai.data.local.PreferencesStore
import com.pendentai.data.local.ReminderEntity
import com.pendentai.data.local.TaskEntity
import com.pendentai.data.local.UserSettings
import com.pendentai.data.remote.EnrollmentPromptDto
import com.pendentai.data.remote.PendentApiClient
import com.pendentai.executors.ActionExecutor
import com.pendentai.executors.CalendarExecutor
import com.pendentai.executors.FollowUpOutcome
import com.pendentai.executors.FollowUpResolver
import com.pendentai.executors.LocalMemoryHit
import com.pendentai.executors.MemorySearchEngine
import com.pendentai.executors.ReminderNotificationScheduler
import com.pendentai.hardware.AgentVisualState
import com.pendentai.hardware.AmbientEventBus
import com.pendentai.hardware.AmbientListeningService
import com.pendentai.hardware.DeviceHealth
import com.pendentai.hardware.DeviceHealthSnapshot
import com.pendentai.hardware.PhoneAudioSource
import com.pendentai.hardware.StatusIndicator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class AppViewModel(application: Application) :
    AndroidViewModel(application), StatusIndicator, DeviceHealth {

    private val db = PendentDatabase.get(application)
    val prefs = PreferencesStore(application)
    private val api = PendentApiClient()
    private val executor = ActionExecutor(application, db)
    private val memorySearch = MemorySearchEngine(application, db)
    private val audioSource = PhoneAudioSource()
    val micLevel: StateFlow<Float> = audioSource.micLevel

    private val _searchResults = MutableStateFlow<List<LocalMemoryHit>>(emptyList())
    val searchResults: StateFlow<List<LocalMemoryHit>> = _searchResults.asStateFlow()

    // Bounded Recall #1: Active follow-up question waiting for a short reply (e.g., "4 PM")
    private var activeFollowUpRequestId: String? = null
    private var activeFollowUpAtMs: Long = 0L

    private val _followUpHint = MutableStateFlow<String?>(null)
    val followUpHint: StateFlow<String?> = _followUpHint.asStateFlow()

    private val _speakerEnrolled = MutableStateFlow(false)
    val speakerEnrolled: StateFlow<Boolean> = _speakerEnrolled.asStateFlow()

    private val _enrollPrompts = MutableStateFlow(
        listOf(
            EnrollmentPromptDto(0, "Hey Pendant, remind me to call home this evening."),
            EnrollmentPromptDto(1, "Hey Pendant, schedule a quick meeting tomorrow at ten."),
            EnrollmentPromptDto(2, "Hey Pendant, take a note about the project budget."),
            EnrollmentPromptDto(3, "Hey Pendant, add an urgent task to finish my slides."),
        )
    )
    val enrollPrompts: StateFlow<List<EnrollmentPromptDto>> = _enrollPrompts.asStateFlow()

    private val _enrollStep = MutableStateFlow<Int?>(null) // null = not in active wizard
    val enrollStep: StateFlow<Int?> = _enrollStep.asStateFlow()

    private val _enrollRecording = MutableStateFlow(false)
    val enrollRecording: StateFlow<Boolean> = _enrollRecording.asStateFlow()

    private val _enrollMessage = MutableStateFlow<String?>(null)
    val enrollMessage: StateFlow<String?> = _enrollMessage.asStateFlow()

    val settings: StateFlow<UserSettings> = prefs.state

    init {
        viewModelScope.launch {
            AmbientEventBus.segments.collect { wav ->
                if (prefs.state.value.ambientEnabled && !prefs.state.value.micMuted) {
                    setState(AgentVisualState.THINKING)
                    val res = api.processVoice(prefs.state.value, wav, "ambient")
                    handleResponse(res)
                }
            }
        }
        viewModelScope.launch {
            AmbientEventBus.muteRequested.collect {
                if (!prefs.state.value.micMuted) toggleMute()
            }
        }
        refreshSpeakerProfile()
    }

    override val visualState = MutableStateFlow(AgentVisualState.IDLE)
    override fun setState(state: AgentVisualState) {
        visualState.value = state
    }

    override val snapshot = MutableStateFlow(
        DeviceHealthSnapshot(
            connected = true,
            sourceLabel = "Phone Mic · Simulated Pendant",
        )
    )

    private val _statusMessage = MutableStateFlow("Tap the orb to speak naturally.")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _lastTimingStrip = MutableStateFlow<String?>(null)
    val lastTimingStrip: StateFlow<String?> = _lastTimingStrip.asStateFlow()

    val pendingActions: StateFlow<List<ActionRequestEntity>> =
        db.actions().observePending().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val allActions: StateFlow<List<ActionRequestEntity>> =
        db.actions().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val reminders: StateFlow<List<ReminderEntity>> =
        db.reminders().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val tasks: StateFlow<List<TaskEntity>> =
        db.tasks().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val notes: StateFlow<List<NoteEntity>> =
        db.notes().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val calendarEvents: StateFlow<List<CalendarLinkEntity>> =
        db.calendar().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val auditLogs: StateFlow<List<AuditLogEntity>> =
        db.audit().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun onMicPermissionChanged(granted: Boolean) {
        snapshot.value = snapshot.value.copy(micPermissionGranted = granted)
    }

    fun toggleMute() {
        val next = !settings.value.micMuted
        if (next && audioSource.isCapturing) audioSource.cancel()
        if (next) AmbientListeningService.stop(getApplication())
        prefs.update { it.copy(micMuted = next) }
        snapshot.value = snapshot.value.copy(muted = next)
        if (!next && settings.value.ambientEnabled) {
            AmbientListeningService.start(getApplication())
        }
        setState(if (next) AgentVisualState.MUTED else if (settings.value.ambientEnabled) AgentVisualState.AMBIENT else AgentVisualState.IDLE)
        _statusMessage.value = if (next) "Microphone locked (privacy mode)." else "Microphone active."
    }

    fun toggleAmbient() {
        val next = !settings.value.ambientEnabled
        prefs.update { it.copy(ambientEnabled = next) }
        if (next && !settings.value.micMuted) {
            AmbientListeningService.start(getApplication())
        } else {
            AmbientListeningService.stop(getApplication())
        }
        if (!settings.value.micMuted) {
            setState(if (next) AgentVisualState.AMBIENT else AgentVisualState.IDLE)
        }
        _statusMessage.value = if (next) "Ambient mode active · say 'Hey Pendant' or speak naturally." else "Direct button mode."
    }

    fun refreshSpeakerProfile() {
        viewModelScope.launch {
            api.getSpeakerProfile(prefs.state.value).onSuccess { dto ->
                _speakerEnrolled.value = dto.enrolled
                if (dto.prompts.isNotEmpty()) _enrollPrompts.value = dto.prompts
            }
        }
    }

    fun startVoiceEnrollment() {
        if (settings.value.ambientEnabled) AmbientListeningService.stop(getApplication())
        viewModelScope.launch {
            _enrollMessage.value = "Starting 4-sentence voice session…"
            api.startSpeakerEnrollment(settings.value)
                .onSuccess {
                    _enrollStep.value = 0
                    _enrollMessage.value = "Tap Record and read sentence 1 aloud."
                }
                .onFailure { err ->
                    _enrollMessage.value = "Could not start enrollment: ${err.message}"
                }
        }
    }

    fun cancelVoiceEnrollment() {
        audioSource.cancel()
        _enrollRecording.value = false
        _enrollStep.value = null
        _enrollMessage.value = null
        if (settings.value.ambientEnabled && !settings.value.micMuted) {
            AmbientListeningService.start(getApplication())
        }
    }

    fun toggleEnrollmentRecord() {
        val step = _enrollStep.value ?: return
        if (_enrollRecording.value) {
            finishEnrollmentSample(step)
            return
        }
        viewModelScope.launch {
            runCatching {
                _enrollRecording.value = true
                _enrollMessage.value = "Listening… read the sentence clearly."
                audioSource.startRecording(1_600L) {
                    finishEnrollmentSample(step)
                }
            }.onFailure { err ->
                _enrollRecording.value = false
                _enrollMessage.value = "Mic error: ${err.message}"
            }
        }
    }

    private fun finishEnrollmentSample(step: Int) {
        viewModelScope.launch {
            _enrollRecording.value = false
            _enrollMessage.value = "Checking voice quality…"
            val wav = audioSource.stopAndEncodeWav()
            if (wav == null || wav.size < 200) {
                _enrollMessage.value = "Too quiet — tap Record and try again."
                return@launch
            }
            api.uploadEnrollmentSample(settings.value, step, wav)
                .onSuccess { res ->
                    if (!res.accepted) {
                        _enrollMessage.value = res.error ?: "Please retry this sentence."
                    } else if (res.completed) {
                        _speakerEnrolled.value = true
                        _enrollStep.value = null
                        _enrollMessage.value = "Voice profile trained! Raw audio deleted."
                        if (settings.value.ambientEnabled && !settings.value.micMuted) {
                            AmbientListeningService.start(getApplication())
                        }
                    } else {
                        _enrollStep.value = step + 1
                        _enrollMessage.value = "Saved ${res.collected}/${res.totalSteps}. Read sentence ${step + 2}."
                    }
                }
                .onFailure { err ->
                    _enrollMessage.value = "Upload failed: ${err.message}"
                }
        }
    }

    fun deleteSpeakerProfile() {
        viewModelScope.launch {
            api.deleteSpeakerProfile(settings.value)
                .onSuccess {
                    _speakerEnrolled.value = false
                    _enrollMessage.value = "Voice profile deleted."
                }
                .onFailure { err ->
                    _enrollMessage.value = "Delete failed: ${err.message}"
                }
        }
    }

    fun clearSearchResults() {
        _searchResults.value = emptyList()
    }

    fun showTodayBriefing() {
        viewModelScope.launch {
            val (recap, hits) = memorySearch.buildTodayBriefing()
            _searchResults.value = hits
            _statusMessage.value = recap
            setState(if (settings.value.ambientEnabled) AgentVisualState.AMBIENT else AgentVisualState.SUCCESS)
        }
    }

    private suspend fun tryHandleFollowUp(transcript: String): Boolean {
        val pendingId = activeFollowUpRequestId ?: return false
        // Follow-up context stays active for 3 minutes only ("bounded")
        if (System.currentTimeMillis() - activeFollowUpAtMs > 180_000L) {
            activeFollowUpRequestId = null
            _followUpHint.value = null
            return false
        }
        val outcome = FollowUpResolver.resolve(transcript) ?: return false
        activeFollowUpRequestId = null
        _followUpHint.value = null
        when (outcome) {
            is FollowUpOutcome.Dismiss -> {
                executor.dismiss(pendingId)
                _statusMessage.value = "Got it — dismissed."
                setState(if (settings.value.ambientEnabled) AgentVisualState.AMBIENT else AgentVisualState.IDLE)
            }
            is FollowUpOutcome.ApproveWithEdits -> {
                val res = executor.approve(pendingId, outcome.date, outcome.time)
                if (res?.status == "failed") {
                    _statusMessage.value = res.confirmationReason ?: "Could not save."
                    setState(AgentVisualState.ERROR)
                } else {
                    _statusMessage.value = res?.confirmationReason ?: "Saved!"
                    setState(AgentVisualState.SUCCESS)
                }
            }
        }
        return true
    }

    fun onOrbTapped() {
        val cfg = settings.value
        if (cfg.micMuted) {
            setState(AgentVisualState.MUTED)
            _statusMessage.value = "Unmute mic first to speak."
            return
        }
        if (audioSource.isCapturing) {
            stopAndSendVoice()
        } else {
            startVoiceCapture()
        }
    }

    private fun startVoiceCapture() {
        val cfg = settings.value
        viewModelScope.launch {
            runCatching {
                setState(AgentVisualState.LISTENING)
                _statusMessage.value = "Listening… pause ${(cfg.silenceWaitMs / 1000.0)}s when done."
                audioSource.startRecording(cfg.silenceWaitMs) {
                    stopAndSendVoice()
                }
            }.onFailure { err ->
                setState(AgentVisualState.ERROR)
                _statusMessage.value = err.message ?: "Mic error."
            }
        }
    }

    private fun stopAndSendVoice() {
        viewModelScope.launch {
            setState(AgentVisualState.THINKING)
            _statusMessage.value = "Transcribing & reasoning…"
            val wav = audioSource.stopAndEncodeWav()
            if (wav == null || wav.size < 200) {
                setState(if (settings.value.ambientEnabled) AgentVisualState.AMBIENT else AgentVisualState.IDLE)
                _statusMessage.value = "No speech captured. Try again."
                return@launch
            }
            val cfg = settings.value
            val mode = if (cfg.ambientEnabled) "ambient" else "direct_button"
            val result = api.processVoice(cfg, wav, mode)
            handleResponse(result)
        }
    }

    fun sendTextCommand(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            if (tryHandleFollowUp(text.trim())) return@launch
            setState(AgentVisualState.THINKING)
            _statusMessage.value = "Analyzing…"
            val cfg = settings.value
            val mode = if (cfg.ambientEnabled) "ambient" else "direct_button"
            val result = api.processText(cfg, text.trim(), mode)
            handleResponse(result)
        }
    }

    private suspend fun handleResponse(result: Result<com.pendentai.data.remote.ProcessResponseDto>) {
        result.onSuccess { dto ->
            dto.voiceTimings?.let { vt ->
                val wakeTag = if (dto.wakeDetected) " · wake" else ""
                val spkTag = dto.speakerConfidence?.let { " · spk ${(it * 100).toInt()}%" } ?: ""
                _lastTimingStrip.value = "stt ${vt.sttMs}ms · llm ${vt.llmMs}ms · total ${vt.totalMs}ms" +
                    (vt.detectedLanguage?.let { " · $it" } ?: "") + wakeTag + spkTag
            }

            // Bounded Recall #1: Check if a short spoken reply answers an open clarifying question
            if (dto.transcript.isNotBlank() && tryHandleFollowUp(dto.transcript)) {
                return@onSuccess
            }

            // Bounded Recall #2 & #3: Grounded Q&A and Daily Briefing straight from SQLCipher
            if (dto.intentCategory == "question" || dto.searchQuery != null) {
                val hits = memorySearch.search(dto.searchQuery ?: dto.transcript, dto.searchFilter)
                _searchResults.value = hits
                _followUpHint.value = null
                activeFollowUpRequestId = null
                setState(if (settings.value.ambientEnabled) AgentVisualState.AMBIENT else AgentVisualState.SUCCESS)
                _statusMessage.value = memorySearch.summarizeHits(hits, dto.searchFilter)
                return@onSuccess
            } else {
                _searchResults.value = emptyList()
            }
            val batch = dto.actions.ifEmpty { listOf(dto.action) }
            val processed = batch.map { item ->
                executor.recordAndMaybeExecute(
                    dto = item,
                    transcript = dto.transcript,
                    latencyMs = dto.latencyMs,
                    settings = settings.value,
                )
            }
            val hasFailed = processed.any { it.status == "failed" }
            val hasPending = processed.any { it.status == "pending" }
            val hasExecuted = processed.any { it.status == "executed" }

            val pendingMissing = processed.firstOrNull {
                it.status == "pending" &&
                    it.eventType in setOf("create_reminder", "create_calendar_event") &&
                    (it.time.isNullOrBlank() || it.date.isNullOrBlank())
            }
            if (pendingMissing != null) {
                activeFollowUpRequestId = pendingMissing.requestId
                activeFollowUpAtMs = System.currentTimeMillis()
                _followUpHint.value = dto.followUpQuestion ?: "Tap the orb to reply with a time, or say “skip”."
            } else {
                activeFollowUpRequestId = null
                _followUpHint.value = null
            }

            setState(
                when {
                    hasFailed -> AgentVisualState.ERROR
                    hasPending -> AgentVisualState.CONFIRM
                    hasExecuted -> AgentVisualState.SUCCESS
                    settings.value.ambientEnabled -> AgentVisualState.AMBIENT
                    else -> AgentVisualState.IDLE
                }
            )
            _statusMessage.value = when {
                hasFailed -> processed.first { it.status == "failed" }.confirmationReason ?: "Action failed."
                pendingMissing != null && !dto.followUpQuestion.isNullOrBlank() -> dto.followUpQuestion
                else -> dto.message
            }
        }.onFailure { err ->
            setState(AgentVisualState.ERROR)
            _statusMessage.value = "Backend unreachable: ${err.message}"
        }
    }

    fun approveAction(
        requestId: String,
        date: String? = null,
        time: String? = null,
        task: String? = null,
        person: String? = null,
    ) {
        viewModelScope.launch {
            if (task != null || person != null) {
                val existing = db.actions().getById(requestId)
                if (existing != null) {
                    db.actions().upsert(
                        existing.copy(
                            task = task?.ifBlank { existing.task } ?: existing.task,
                            person = person?.ifBlank { null } ?: existing.person,
                        )
                    )
                }
            }
            val res = executor.approve(requestId, date, time)
            if (res?.status == "failed") {
                setState(AgentVisualState.ERROR)
                _statusMessage.value = res.confirmationReason ?: "Action failed."
            } else {
                _statusMessage.value = res?.confirmationReason ?: "Action approved & saved."
                if (pendingActions.value.isEmpty()) setState(AgentVisualState.SUCCESS)
            }
        }
    }

    fun addManualReminder(title: String, date: String?, time: String?) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val id = "rem_${UUID.randomUUID().toString().take(12)}"
            db.reminders().upsert(
                ReminderEntity(
                    id = id,
                    title = title.trim(),
                    dueDate = date?.ifBlank { null },
                    dueTime = time?.ifBlank { null },
                )
            )
            com.pendentai.executors.ReminderNotificationScheduler.schedule(
                getApplication(), id, title.trim(), date?.ifBlank { null }, time?.ifBlank { null }
            )
        }
    }

    fun addManualTask(title: String, date: String?) {
        if (title.isBlank()) return
        viewModelScope.launch {
            db.tasks().upsert(
                TaskEntity(
                    id = "tsk_${UUID.randomUUID().toString().take(12)}",
                    title = title.trim(),
                    dueDate = date?.ifBlank { null },
                )
            )
        }
    }

    fun openCalendarEvent(androidEventId: Long?) {
        CalendarExecutor.openEvent(getApplication(), androidEventId)
    }

    fun openClockAlarm(title: String, dueTime: String?) {
        ReminderNotificationScheduler.openClockAlarm(getApplication(), title, dueTime)
    }

    fun sendTestAlert(): String {
        val status = ReminderNotificationScheduler.scheduleTestAlert(getApplication(), 5)
        _statusMessage.value = "Test alert in 5s · $status"
        return status
    }

    fun writableCalendars(): List<String> =
        CalendarExecutor.listWritableCalendarNames(getApplication())

    fun canScheduleExactAlarms(): Boolean =
        ReminderNotificationScheduler.canScheduleExact(getApplication())

    fun openExactAlarmSettings() {
        ReminderNotificationScheduler.openExactAlarmSettings(getApplication())
    }

    fun dismissAction(requestId: String) {
        viewModelScope.launch {
            executor.dismiss(requestId)
            _statusMessage.value = "Action dismissed."
        }
    }

    fun undoAction(requestId: String) {
        viewModelScope.launch {
            executor.undo(requestId)
            _statusMessage.value = "Action undone."
        }
    }

    fun toggleReminderDone(item: ReminderEntity) {
        viewModelScope.launch {
            db.reminders().setStatus(item.id, if (item.status == "done") "open" else "done")
        }
    }

    fun toggleTaskDone(item: TaskEntity) {
        viewModelScope.launch {
            db.tasks().setStatus(item.id, if (item.status == "done") "open" else "done")
        }
    }

    fun addQuickNote(title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            db.notes().upsert(
                NoteEntity(
                    id = "not_${UUID.randomUUID().toString().take(12)}",
                    title = title.trim(),
                    body = title.trim(),
                )
            )
        }
    }

    fun testConnection(onResult: (String) -> Unit) {
        viewModelScope.launch {
            api.health(settings.value)
                .onSuccess { h ->
                    onResult("Connected · v${h.version} · whisper:${h.whisperModel ?: "n/a"}")
                }
                .onFailure { e ->
                    onResult("Failed: ${e.message}")
                }
        }
    }

    fun wipeAllLocalData() {
        viewModelScope.launch {
            db.reminders().clearAll()
            db.tasks().clearAll()
            db.notes().clearAll()
            db.calendar().clearAll()
            db.actions().clearAll()
            db.audit().clearAll()
            _statusMessage.value = "All local encrypted data wiped."
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioSource.cancel()
    }
}
