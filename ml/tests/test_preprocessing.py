"""Unit tests for FedWell preprocessing factories and leakage safeguards."""

from __future__ import annotations

from pathlib import Path
import sys

import numpy as np
import pandas as pd
import pytest
from sklearn.exceptions import NotFittedError

ML_ROOT = Path(__file__).resolve().parent.parent
ML_SRC = ML_ROOT / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from config import ALL_ML_FEATURES  # noqa: E402
from feature_engineering import build_feature_matrix  # noqa: E402
from preprocessing import build_preprocessing_steps, build_preprocessor  # noqa: E402


def _synthetic_raw_df() -> pd.DataFrame:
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
            },
            {
                "participant_code": "SYNTH-02",
                "local_date": "2026-12-10",
                "total_screen_minutes": 60,
                "unlock_count": 12,
                "app_open_count": 30,
                "app_switch_count": 15,
                "unique_apps_used": 5,
                "session_count": 4,
                "average_session_seconds": 600.0,
                "longest_session_seconds": 1200,
                "short_session_count": 1,
                "average_session_gap_seconds": 150.0,
                "night_usage_minutes": 12,
            },
            {
                "participant_code": "SYNTH-03",
                "local_date": "2026-12-10",
                "total_screen_minutes": 180,
                "unlock_count": 36,
                "app_open_count": 90,
                "app_switch_count": 60,
                "unique_apps_used": 12,
                "session_count": 12,
                "average_session_seconds": 900.0,
                "longest_session_seconds": 2400,
                "short_session_count": 3,
                "average_session_gap_seconds": 450.0,
                "night_usage_minutes": 45,
            },
        ]
    )


def test_preprocessor_starts_unfitted() -> None:
    prep = build_preprocessor(scale_features=True)
    X = build_feature_matrix(_synthetic_raw_df())
    with pytest.raises(NotFittedError):
        prep.transform(X)


def test_median_imputation_and_zero_denominator_handling() -> None:
    raw = _synthetic_raw_df()
    raw.loc[1, "total_screen_minutes"] = 0  # produces NaNs for screen-hour/minute engineered features
    raw.loc[1, "session_count"] = 0  # produces NaN for short_session_ratio
    X = build_feature_matrix(raw)

    assert np.isnan(X.loc[1, "unlock_intensity"])
    assert np.isnan(X.loc[1, "short_session_ratio"])

    prep = build_preprocessor(scale_features=False)
    transformed = prep.fit_transform(X)

    assert transformed.shape == (3, 18)
    assert np.isfinite(transformed).all()

    # Row 1 unlock_intensity should receive median of rows 0 (12.0) and 2 (12.0)
    unlock_intensity_idx = ALL_ML_FEATURES.index("unlock_intensity")
    assert transformed[1, unlock_intensity_idx] == pytest.approx(12.0)


def test_model_specific_scaling_vs_unscaled() -> None:
    X = build_feature_matrix(_synthetic_raw_df())

    unscaled = build_preprocessor(scale_features=False).fit_transform(X)
    scaled = build_preprocessor(scale_features=True).fit_transform(X)

    screen_idx = ALL_ML_FEATURES.index("total_screen_minutes")
    np.testing.assert_allclose(unscaled[:, screen_idx], [120.0, 60.0, 180.0])
    assert scaled[:, screen_idx].mean() == pytest.approx(0.0, abs=1e-12)
    assert scaled[:, screen_idx].std(ddof=0) == pytest.approx(1.0, abs=1e-12)

    assert "scaler" not in dict(build_preprocessing_steps(scale_features=False))
    assert "scaler" in dict(build_preprocessing_steps(scale_features=True))


def test_canonical_feature_ordering_is_restored() -> None:
    X = build_feature_matrix(_synthetic_raw_df())
    shuffled = X[list(reversed(X.columns))].copy()

    prep_canonical = build_preprocessor(scale_features=True)
    prep_shuffled = build_preprocessor(scale_features=True)

    np.testing.assert_allclose(
        prep_canonical.fit_transform(X),
        prep_shuffled.fit_transform(shuffled),
    )


def test_entirely_missing_training_feature_fails_clearly() -> None:
    X = build_feature_matrix(_synthetic_raw_df())
    X["night_usage_minutes"] = np.nan

    prep = build_preprocessor(scale_features=False)
    with pytest.raises(ValueError, match="night_usage_minutes"):
        prep.fit(X)


def test_missing_feature_column_raises_clear_error() -> None:
    X = build_feature_matrix(_synthetic_raw_df()).drop(columns=["unlock_intensity"])
    prep = build_preprocessor(scale_features=True)
    with pytest.raises(ValueError, match="unlock_intensity"):
        prep.fit(X)


def test_preprocessing_fits_only_on_training_partition() -> None:
    X_train = build_feature_matrix(_synthetic_raw_df())
    X_test = build_feature_matrix(_synthetic_raw_df().iloc[[0]].copy())
    X_test["total_screen_minutes"] = 1_000_000.0
    X_test["unlock_count"] = np.nan

    prep = build_preprocessor(scale_features=True)
    prep.fit(X_train)
    out_test = prep.transform(X_test)

    # Median from X_train unlock_count is 24.0 (mean=24.0, std=sqrt(96) -> z=0.0)
    unlock_idx = ALL_ML_FEATURES.index("unlock_count")
    assert out_test[0, unlock_idx] == pytest.approx(0.0, abs=1e-12)
    assert prep.named_steps["imputer"].statistics_[ALL_ML_FEATURES.index("total_screen_minutes")] == pytest.approx(120.0)
