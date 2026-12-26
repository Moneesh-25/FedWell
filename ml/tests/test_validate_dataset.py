"""Unit tests for FedWell dataset validation rules."""

from __future__ import annotations

from pathlib import Path
import sys

import pandas as pd

ML_SRC = Path(__file__).resolve().parent.parent / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from validate_dataset import validate_dataframe  # noqa: E402


def _base_valid_row() -> dict[str, object]:
    return {
        "participant_code": "SYNTH-001",
        "local_date": "2026-12-11",
        "total_screen_minutes": 120,
        "habitual_checking_score": 3,
        "perceived_overuse_score": 2,
        "state_fomo_score": 2,
        "unlock_count": 20,
        "app_open_count": 45,
        "app_switch_count": 30,
        "unique_apps_used": 8,
        "session_count": 10,
        "average_session_seconds": 720.0,
        "longest_session_seconds": 1800,
        "short_session_count": 3,
        "average_session_gap_seconds": 600.0,
        "night_usage_minutes": 15,
    }


def test_valid_record_passes_without_errors_or_warnings() -> None:
    df = pd.DataFrame([_base_valid_row()])
    report = validate_dataframe(df)
    assert report.is_valid
    assert report.errors == []
    assert report.warnings == []


def test_missing_required_column_fails() -> None:
    row = _base_valid_row()
    del row["unlock_count"]
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert "unlock_count" in report.missing_columns


def test_missing_value_fails() -> None:
    row = _base_valid_row()
    row["state_fomo_score"] = None
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert report.missing_values["state_fomo_score"] == 1


def test_duplicate_participant_date_fails() -> None:
    df = pd.DataFrame([_base_valid_row(), _base_valid_row()])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert any("duplicate" in err.lower() and "participant_code" in err for err in report.errors)


def test_different_participants_same_date_passes() -> None:
    row_a = _base_valid_row()
    row_b = _base_valid_row()
    row_b["participant_code"] = "SYNTH-002"
    df = pd.DataFrame([row_a, row_b])
    report = validate_dataframe(df)
    assert report.is_valid
    assert report.errors == []


def test_negative_behavioural_feature_fails() -> None:
    row = _base_valid_row()
    row["app_switch_count"] = -1
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert any("app_switch_count" in err for err in report.errors)


def test_questionnaire_score_out_of_range_fails() -> None:
    row = _base_valid_row()
    row["habitual_checking_score"] = 6
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert any("habitual_checking_score" in err for err in report.errors)


def test_invalid_date_fails() -> None:
    row = _base_valid_row()
    row["local_date"] = "11-12-2026"
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert not report.is_valid
    assert any("local_date" in err for err in report.errors)


def test_session_consistency_emits_diagnostic_warning_only() -> None:
    row = _base_valid_row()
    row["longest_session_seconds"] = 300  # below average_session_seconds=720.0
    row["short_session_count"] = 12       # exceeds session_count=10
    df = pd.DataFrame([row])
    report = validate_dataframe(df)
    assert report.is_valid
    assert len(report.warnings) >= 2


def test_fractional_questionnaire_scores_pass_validation() -> None:
    row_a = _base_valid_row()
    row_a["habitual_checking_score"] = 2.0000
    row_a["perceived_overuse_score"] = 2.3333
    row_a["state_fomo_score"] = 3.3333

    row_b = _base_valid_row()
    row_b["participant_code"] = "SYNTH-002"
    row_b["habitual_checking_score"] = 3.6667
    row_b["perceived_overuse_score"] = 4.6667
    row_b["state_fomo_score"] = 1.0000

    df = pd.DataFrame([row_a, row_b])
    report = validate_dataframe(df)
    assert report.is_valid
    assert report.errors == []


def test_fractional_questionnaire_score_out_of_range_fails() -> None:
    row_low = _base_valid_row()
    row_low["habitual_checking_score"] = 0.9999
    low_report = validate_dataframe(pd.DataFrame([row_low]))
    assert not low_report.is_valid
    assert any("habitual_checking_score" in err for err in low_report.errors)

    row_high = _base_valid_row()
    row_high["state_fomo_score"] = 5.0001
    high_report = validate_dataframe(pd.DataFrame([row_high]))
    assert not high_report.is_valid
    assert any("state_fomo_score" in err for err in high_report.errors)
