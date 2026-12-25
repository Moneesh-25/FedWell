"""Unit and numerical-equivalence tests for FedWell config and feature engineering."""

from __future__ import annotations

from pathlib import Path
import sys

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
ML_SRC = ML_ROOT / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from config import (  # noqa: E402
    ALL_ML_FEATURES,
    DATE_COLUMN,
    ENGINEERED_FEATURES,
    ORIGINAL_BEHAVIOURAL_FEATURES,
    PARTICIPANT_GROUP_COLUMN,
    TARGET_COLUMNS,
)
from feature_engineering import (  # noqa: E402
    add_engineered_features,
    build_feature_matrix,
    compute_engineered_features,
)


def _synthetic_records() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "participant_code": "SYNTH-01",
                "local_date": "2026-12-10",
                "total_screen_minutes": 120,
                "unlock_count": 24,
                "app_open_count": 60,
                "app_switch_count": 40,
                "unique_apps_used": 10,
                "session_count": 8,
                "average_session_seconds": 900.0,
                "longest_session_seconds": 1800,
                "short_session_count": 2,
                "average_session_gap_seconds": 300.0,
                "night_usage_minutes": 30,
                "habitual_checking_score": 4,
                "perceived_overuse_score": 3,
                "state_fomo_score": 2,
            },
            {
                "participant_code": "SYNTH-02",
                "local_date": "2026-12-11",
                "total_screen_minutes": 60,
                "unlock_count": 15,
                "app_open_count": 30,
                "app_switch_count": 18,
                "unique_apps_used": 6,
                "session_count": 5,
                "average_session_seconds": 600.0,
                "longest_session_seconds": 1200,
                "short_session_count": 1,
                "average_session_gap_seconds": 150.0,
                "night_usage_minutes": 12,
                "habitual_checking_score": 2,
                "perceived_overuse_score": 2,
                "state_fomo_score": 1,
            },
        ]
    )


def _notebook_reference_features(df: pd.DataFrame) -> pd.DataFrame:
    """Exact notebook formula reference for regression equivalence checks."""
    work = df.copy()
    screen_hours = (work["total_screen_minutes"] / 60).replace(0, np.nan)
    sessions = work["session_count"].replace(0, np.nan)
    screen_minutes = work["total_screen_minutes"].replace(0, np.nan)

    work["unlock_intensity"] = work["unlock_count"] / screen_hours
    work["app_switch_intensity"] = work["app_switch_count"] / screen_hours
    work["app_open_intensity"] = work["app_open_count"] / screen_hours
    work["short_session_ratio"] = work["short_session_count"] / sessions
    work["session_intensity"] = work["session_count"] / screen_hours
    work["night_usage_ratio"] = work["night_usage_minutes"] / screen_minutes
    work["session_gap_minutes"] = work["average_session_gap_seconds"] / 60

    X = work[list(ORIGINAL_BEHAVIOURAL_FEATURES) + list(ENGINEERED_FEATURES)].copy()
    return X.replace([np.inf, -np.inf], np.nan)


def test_correct_feature_calculations() -> None:
    df = _synthetic_records()
    engineered = compute_engineered_features(df)

    assert list(engineered.columns) == list(ENGINEERED_FEATURES)
    assert engineered.loc[0, "unlock_intensity"] == pytest.approx(12.0)
    assert engineered.loc[0, "app_switch_intensity"] == pytest.approx(20.0)
    assert engineered.loc[0, "app_open_intensity"] == pytest.approx(30.0)
    assert engineered.loc[0, "short_session_ratio"] == pytest.approx(0.25)
    assert engineered.loc[0, "session_intensity"] == pytest.approx(4.0)
    assert engineered.loc[0, "night_usage_ratio"] == pytest.approx(0.25)
    assert engineered.loc[0, "session_gap_minutes"] == pytest.approx(5.0)


def test_zero_denominators_produce_nan_without_inf() -> None:
    df = _synthetic_records()
    df.loc[0, "total_screen_minutes"] = 0
    df.loc[0, "session_count"] = 0

    X = build_feature_matrix(df)
    assert np.isnan(X.loc[0, "unlock_intensity"])
    assert np.isnan(X.loc[0, "app_switch_intensity"])
    assert np.isnan(X.loc[0, "app_open_intensity"])
    assert np.isnan(X.loc[0, "short_session_ratio"])
    assert np.isnan(X.loc[0, "session_intensity"])
    assert np.isnan(X.loc[0, "night_usage_ratio"])
    assert X.loc[0, "session_gap_minutes"] == pytest.approx(5.0)
    assert not np.isinf(X.to_numpy()).any()


def test_missing_values_handled_without_error() -> None:
    df = _synthetic_records()
    df.loc[1, "unlock_count"] = np.nan
    df.loc[1, "average_session_gap_seconds"] = None

    X = build_feature_matrix(df)
    assert np.isnan(X.loc[1, "unlock_count"])
    assert np.isnan(X.loc[1, "unlock_intensity"])
    assert np.isnan(X.loc[1, "session_gap_minutes"])
    assert np.isfinite(X.loc[0].to_numpy()).all()


def test_missing_required_columns_raises_clear_error() -> None:
    df = _synthetic_records().drop(columns=["app_switch_count", "night_usage_minutes"])
    with pytest.raises(ValueError, match="app_switch_count.*night_usage_minutes"):
        compute_engineered_features(df)


def test_input_dataframe_is_not_mutated() -> None:
    df = _synthetic_records()
    snapshot = df.copy(deep=True)

    _ = compute_engineered_features(df)
    _ = add_engineered_features(df)
    _ = build_feature_matrix(df)

    pd.testing.assert_frame_equal(df, snapshot)


def test_feature_ordering_is_preserved() -> None:
    df = _synthetic_records()
    # Shuffle column order before calling build_feature_matrix
    shuffled = df[list(reversed(df.columns))].copy()
    X = build_feature_matrix(shuffled)

    assert len(X.columns) == 18
    assert list(X.columns) == list(ALL_ML_FEATURES)


def test_infinite_inputs_are_replaced_with_nan() -> None:
    df = _synthetic_records()
    df["average_session_gap_seconds"] = df["average_session_gap_seconds"].astype(float)
    df["unlock_count"] = df["unlock_count"].astype(float)
    df.loc[0, "average_session_gap_seconds"] = np.inf
    df.loc[1, "unlock_count"] = -np.inf

    X = build_feature_matrix(df)
    assert not np.isinf(X.to_numpy()).any()
    assert np.isnan(X.loc[0, "session_gap_minutes"])
    assert np.isnan(X.loc[1, "unlock_count"])
    assert np.isnan(X.loc[1, "unlock_intensity"])


def test_no_target_or_identifier_leakage() -> None:
    df = _synthetic_records()
    df["participant_id"] = ["id-1", "id-2"]
    df["participant_alias"] = ["P-01", "P-02"]

    X_base = build_feature_matrix(df)

    forbidden = {
        PARTICIPANT_GROUP_COLUMN,
        "participant_id",
        "participant_alias",
        DATE_COLUMN,
        *TARGET_COLUMNS,
    }
    assert forbidden.isdisjoint(set(X_base.columns))

    mutated = df.copy()
    mutated["participant_code"] = ["OTHER-1", "OTHER-2"]
    mutated["local_date"] = ["2099-01-01", "2099-01-02"]
    for t in TARGET_COLUMNS:
        mutated[t] = [5, 5]

    X_mutated = build_feature_matrix(mutated)
    pd.testing.assert_frame_equal(X_base, X_mutated)


def test_empty_input_behaviour() -> None:
    df = _synthetic_records().iloc[0:0].copy()

    engineered = compute_engineered_features(df)
    assert engineered.empty
    assert list(engineered.columns) == list(ENGINEERED_FEATURES)
    assert all(dtype == np.dtype("float64") for dtype in engineered.dtypes)

    X = build_feature_matrix(df)
    assert X.empty
    assert list(X.columns) == list(ALL_ML_FEATURES)
    assert all(dtype == np.dtype("float64") for dtype in X.dtypes)


def test_numerical_equivalence_with_notebook_on_local_dataset() -> None:
    dataset_path = ML_ROOT / "data" / "raw" / "daily_records.csv"
    if not dataset_path.exists():
        pytest.skip("Local raw dataset not present; skipping equivalence check against export.")

    df = pd.read_csv(dataset_path)
    expected_X = _notebook_reference_features(df).astype(float)
    actual_X = build_feature_matrix(df)

    assert list(actual_X.columns) == list(expected_X.columns)
    assert actual_X.shape == expected_X.shape
    pd.testing.assert_frame_equal(actual_X, expected_X, rtol=1e-12, atol=1e-12)
