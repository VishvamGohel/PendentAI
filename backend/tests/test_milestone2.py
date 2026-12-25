"""Unit tests for Milestone 2 backend features:
- Step 2: 4-sentence speaker enrollment, quality gate, consistency, owner vs other voice, delete
- Step 5: Wake phrase detection + fuzzy Whisper tolerance + stripping
- Step 4: Read-only personal memory search across reminders, tasks, notes, calendar
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

import numpy as np

BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from api.schemas import SourceMode, TextProcessRequest
from config import Settings
from execution.store import ExecutionStore
from orchestrator.llm_adapter import RuleBasedProvider
from orchestrator.orchestrator import AgentOrchestrator
from perception.pipeline import SAMPLE_RATE_HZ
from perception.speaker_verify import ENROLLMENT_PROMPTS, SpeakerVerificationManager
from perception.wake_phrase import detect_wake_phrase


def _synth_voice(f0_hz: float, duration_s: float = 1.6, seed: int = 0) -> np.ndarray:
    """Synthetic harmonic tone mimicking distinct vocal formant/pitch profiles for tests."""
    rng = np.random.default_rng(seed)
    t = np.linspace(0, duration_s, int(SAMPLE_RATE_HZ * duration_s), endpoint=False)
    sig = np.zeros_like(t)
    for h in range(1, 10):
        # Different harmonic rolloff makes each speaker's spectral envelope distinct
        amp = (1.0 / (h ** 1.15)) * (1.0 + 0.15 * np.sin(h + seed * 0.3))
        sig += amp * np.sin(2 * np.pi * f0_hz * h * t)
    sig = sig / np.max(np.abs(sig)) * 0.45
    sig += rng.normal(0, 0.005, size=t.shape)
    return sig.astype(np.float32)


class TestMilestone2Features(unittest.TestCase):
    def setUp(self) -> None:
        self.store = ExecutionStore(":memory:")
        self.spk = SpeakerVerificationManager(self.store)
        self.orch = AgentOrchestrator(
            settings=Settings(env="development", device_api_token=""),
            store=self.store,
            providers=[RuleBasedProvider()],
        )

    def tearDown(self) -> None:
        self.store.close()

    def test_wake_phrase_fuzzy_variants(self) -> None:
        for phrase, exp_rest in [
            ("Hey Pendant, remind me to call Rahul at 10 AM.", "remind me to call Rahul at 10 AM"),
            ("Okay pendent take a note about pricing", "take a note about pricing"),
            ("Hi pennant, schedule a meeting tomorrow at 4 PM", "schedule a meeting tomorrow at 4 PM"),
            ("Hey pending add a task to buy milk", "add a task to buy milk"),
        ]:
            w = detect_wake_phrase(phrase)
            self.assertTrue(w.detected, phrase)
            self.assertEqual(w.stripped_text, exp_rest)

        non = detect_wake_phrase("Remind me to call Rahul tomorrow.")
        self.assertFalse(non.detected)

    def test_four_sentence_speaker_enrollment_and_verify(self) -> None:
        self.assertEqual(len(ENROLLMENT_PROMPTS), 4)
        self.spk.start_session()

        # Too-quiet clip must be rejected cleanly
        quiet = np.zeros(int(SAMPLE_RATE_HZ * 1.5), dtype=np.float32)
        bad = self.spk.enroll_sample(0, quiet)
        self.assertFalse(bad["accepted"])

        # Owner enrolls all 4 sentences (~135 Hz voice)
        for step in range(4):
            sample = _synth_voice(135.0 + step * 1.5, duration_s=1.5, seed=step)
            res = self.spk.enroll_sample(step, sample)
            self.assertTrue(res["accepted"], res)
            self.assertEqual(res["completed"], step == 3)

        status = self.spk.get_profile_status()
        self.assertTrue(status["enrolled"])
        self.assertEqual(status["samples_count"], 4)

        # Owner voice verifies strongly
        owner_probe = _synth_voice(136.0, duration_s=1.5, seed=99)
        owner_res = self.spk.verify(owner_probe)
        self.assertTrue(owner_res.verified, owner_res)
        self.assertGreaterEqual(owner_res.score or 0.0, owner_res.threshold)

        # Very different speaker (~360 Hz voice) scores much lower than owner
        other_probe = _synth_voice(360.0, duration_s=1.5, seed=200)
        other_res = self.spk.verify(other_probe)
        self.assertLess(other_res.score or 1.0, owner_res.score or 0.0)

        # Delete wipes profile cleanly
        self.spk.delete_profile()
        self.assertFalse(self.spk.get_profile_status()["enrolled"])

    def test_personal_memory_search_answers_question(self) -> None:
        self.orch.process_text(
            TextProcessRequest(
                text="Take a note: marketing budget ideas include YouTube shorts and college demos.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp="2026-12-25T10:00:00+05:30",
                timezone="Asia/Kolkata",
            )
        )
        ans = self.orch.process_text(
            TextProcessRequest(
                text="What were my marketing budget ideas?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp="2026-12-25T10:05:00+05:30",
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(ans.intent_category.value, "question")
        self.assertEqual(ans.action.event_type.value, "none")
        self.assertGreaterEqual(len(ans.search_results), 1)
        self.assertIn("marketing budget", (ans.search_results[0].title or "").lower())

    def test_memory_search_v2_precision_cases(self) -> None:
        now_iso = "2026-12-25T10:00:00+05:30"
        for text in [
            "Remind me to call Dharm tomorrow at 10 AM.",
            "Remind me to pay electricity bill today at 6 PM.",
            "Take a note: podcast idea about wearable mics.",
            "Take a note: second note about packaging.",
            "Add a task to fix the login bug.",
        ]:
            self.orch.process_text(
                TextProcessRequest(
                    text=text,
                    source_mode=SourceMode.DIRECT_BUTTON,
                    client_timestamp=now_iso,
                    timezone="Asia/Kolkata",
                )
            )

        # 1. Date + type filter returns ONLY tomorrow's reminder (never dumps all 5 items!)
        r_tom = self.orch.process_text(
            TextProcessRequest(
                text="What reminders do I have tomorrow?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(len(r_tom.search_results), 1)
        self.assertIn("dharm", (r_tom.search_results[0].title or "").lower())

        # 2. Fuzzy typo on person name ("Darm" -> "Dharm")
        r_typo = self.orch.process_text(
            TextProcessRequest(
                text="Do I have any reminder for Darm?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(len(r_typo.search_results), 1)
        self.assertEqual(r_typo.search_results[0].person, "Dharm")

        # 3. Plural/singular stemming ("ideas" matches "idea") + type filter
        r_stem = self.orch.process_text(
            TextProcessRequest(
                text="What were my podcast ideas?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(len(r_stem.search_results), 1)
        self.assertEqual(r_stem.search_results[0].kind, "note")

        # 4. Singular "my latest note" returns strictly 1 item
        r_latest = self.orch.process_text(
            TextProcessRequest(
                text="What is my latest note?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(len(r_latest.search_results), 1)
        self.assertEqual(r_latest.search_results[0].kind, "note")

        # 5. Non-matching question returns EMPTY list (never dumps everything!)
        r_miss = self.orch.process_text(
            TextProcessRequest(
                text="Do I have any notes about scuba diving?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(r_miss.search_results, [])

    def test_bounded_conversational_recall_features(self) -> None:
        now_iso = "2026-12-25T10:00:00+05:30"

        # #1 Clarifying follow-up when missing time
        r_ask = self.orch.process_text(
            TextProcessRequest(
                text="Remind me to call Rahul tomorrow.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertIsNotNone(r_ask.follow_up_question)
        self.assertIn("time", (r_ask.follow_up_question or "").lower())

        # #2 Grounded Q&A reply_text
        self.orch.process_text(
            TextProcessRequest(
                text="Remind me to pay electricity bill today at 6 PM.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        r_qa = self.orch.process_text(
            TextProcessRequest(
                text="Do I have any reminder for electricity?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertIsNotNone(r_qa.reply_text)
        self.assertIn("electricity", (r_qa.reply_text or "").lower())

        # #3 Daily briefing ("Catch me up on today")
        r_brief = self.orch.process_text(
            TextProcessRequest(
                text="Catch me up on today.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertTrue(r_brief.search_filter.is_briefing)
        self.assertGreaterEqual(len(r_brief.search_results), 1)
        self.assertIn("2026-12-25", r_brief.reply_text or "")

    def test_memory_recall_v3_status_opener_and_events(self) -> None:
        now_iso = "2026-12-25T10:00:00+05:30"
        # Seed open task, urgent task, completed reminder, open reminder, and future event
        self.orch.process_text(
            TextProcessRequest(
                text="Add a task to finish the pitch deck.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.orch.process_text(
            TextProcessRequest(
                text="Create an urgent task to fix the payment crash.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        rem = self.orch.process_text(
            TextProcessRequest(
                text="Remind me to drink water today at 11 AM.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        # Mark reminder DONE (checked off!)
        self.store.complete_reminder("drink water")
        # Create calendar event via approval
        cal = self.orch.process_text(
            TextProcessRequest(
                text="Schedule a meeting with Rahul tomorrow at 4 PM.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        from api.schemas import ActionDecisionRequest
        self.orch.decide_action(cal.request_id, ActionDecisionRequest(decision="approve"))

        # 1. Exact user phrase: "Can you remind me what are the tasks I have right now?"
        # Must return ONLY open TASKS (zero reminders, zero done items!)
        r_tasks = self.orch.process_text(
            TextProcessRequest(
                text="Can you remind me what are the tasks I have right now?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(r_tasks.search_filter.target_types, ["task"])
        self.assertEqual(r_tasks.search_filter.status_filter, "open")
        self.assertEqual(len(r_tasks.search_results), 2)
        self.assertTrue(all(h.kind == "task" for h in r_tasks.search_results))

        # 2. Checked-off reminder must NOT appear in default open reminder query
        r_open_rem = self.orch.process_text(
            TextProcessRequest(
                text="What reminders do I have?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(r_open_rem.search_results, [])
        self.assertIn("no open reminders", (r_open_rem.reply_text or "").lower())

        # 3. Completed reminder DOES appear when explicitly asked
        r_done_rem = self.orch.process_text(
            TextProcessRequest(
                text="What reminders did I complete?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(len(r_done_rem.search_results), 1)
        self.assertIn("water", (r_done_rem.search_results[0].title or "").lower())

        # 4. "What events do I have?" returns upcoming calendar event
        r_events = self.orch.process_text(
            TextProcessRequest(
                text="What events do I have?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(r_events.search_filter.target_types, ["calendar"])
        self.assertEqual(r_events.search_filter.time_scope, "upcoming")
        self.assertEqual(len(r_events.search_results), 1)
        self.assertEqual(r_events.search_results[0].kind, "calendar")

        # 5. Count + priority filter
        r_count = self.orch.process_text(
            TextProcessRequest(
                text="How many urgent tasks are left?",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(r_count.search_filter.query_type, "count")
        self.assertEqual(r_count.search_filter.priority_filter, "high")
        self.assertEqual(len(r_count.search_results), 1)
        self.assertIn("1 open task", (r_count.reply_text or "").lower())

    def test_generic_type_nouns_stripped_from_llm_keywords(self) -> None:
        from api.schemas import EventType, IntentCategory, LLMExtractionOutput, SearchFilter

        class StubHinglishLLM:
            name = "stub_llm"

            def extract_many(self, *, text, source_mode, now, timezone_name):
                return [
                    LLMExtractionOutput(
                        intent_category=IntentCategory.QUESTION,
                        event_type=EventType.NONE,
                        confidence=0.96,
                        search_filter=SearchFilter(
                            raw_query=text,
                            detected_language="hinglish",
                            target_types=["calendar"],
                            status_filter="open",
                            time_scope="tomorrow",
                            date="2026-12-26",
                            keywords=["meeting"],
                        ),
                    )
                ]

        now_iso = "2026-12-25T10:00:00+05:30"
        cal = self.orch.process_text(
            TextProcessRequest(
                text="Schedule Sync with Rahul tomorrow at 4 PM.",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        from api.schemas import ActionDecisionRequest
        self.orch.decide_action(cal.request_id, ActionDecisionRequest(decision="approve"))

        llm_orch = AgentOrchestrator(
            settings=Settings(env="development", device_api_token=""),
            store=self.store,
            providers=[StubHinglishLLM()],
        )
        ans = llm_orch.process_text(
            TextProcessRequest(
                text="Mere kal ke meetings batao",
                source_mode=SourceMode.DIRECT_BUTTON,
                client_timestamp=now_iso,
                timezone="Asia/Kolkata",
            )
        )
        self.assertEqual(ans.search_filter.target_types, ["calendar"])
        self.assertEqual(ans.search_filter.keywords, [])
        self.assertEqual(len(ans.search_results), 1)
        self.assertIn("rahul", (ans.search_results[0].title or "").lower())


if __name__ == "__main__":
    unittest.main()
