"""Reusable row-wise feature engineering for FedWell behavioural records.

All transformations are strictly row-local: no cross-row aggregations, imputers,
or scalers are fitted here, preventing participant or temporal data leakage.
"""

from __future__ import annotations

from typing import Iterable

import numpy as np
import pandas as pd

if __package__:
    from .config import (
        ALL_ML_FEATURES,
        DATE_COLUMN,
        ENGINEERED_FEATURES,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        PARTICIPANT_GROUP_COLUMN,
        TARGET_COLUMNS,
    )
else:
    from config import (  # type: ignore[no-redef]
        ALL_ML_FEATURES,
        DATE_COLUMN,
        ENGINEERED_FEATURES,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        PARTICIPANT_GROUP_COLUMN,
        TARGET_COLUMNS,
    )


def _check_required_columns(df: pd.DataFrame, required: Iterable[str]) -> None:
    """Raise a clear ValueError if any required columns are missing."""
    missing = [col for col in required if col not in df.columns]
    if missing:
        raise ValueError(
            f"Missing required column(s) for feature engineering: {', '.join(missing)}"
        )


def _as_float_series(df: pd.DataFrame, column: str) -> pd.Series:
    """Convert a DataFrame column to float64, raising ValueError on non-numeric strings."""
    try:
        numeric = pd.to_numeric(df[column], errors="raise")
    except (TypeError, ValueError) as exc:
        raise ValueError(
            f"Column '{column}' contains non-numeric values and cannot be engineered."
        ) from exc
    return numeric.astype(float)


def compute_engineered_features(df: pd.DataFrame) -> pd.DataFrame:
    """Compute the 7 derived behavioural features without mutating the input DataFrame.

    Formulas (matching the verified FedWell notebooks):
      - unlock_intensity = unlock_count / (total_screen_minutes / 60)
      - app_switch_intensity = app_switch_count / (total_screen_minutes / 60)
      - app_open_intensity = app_open_count / (total_screen_minutes / 60)
      - short_session_ratio = short_session_count / session_count
      - session_intensity = session_count / (total_screen_minutes / 60)
      - night_usage_ratio = night_usage_minutes / total_screen_minutes
      - session_gap_minutes = average_session_gap_seconds / 60

    Zero denominators and infinities are mapped to NaN consistently across rows.
    """
    _check_required_columns(df, ORIGINAL_BEHAVIOURAL_FEATURES)

    if df.empty:
        return pd.DataFrame(
            {col: pd.Series(dtype="float64") for col in ENGINEERED_FEATURES},
            index=df.index.copy(),
        )

    total_screen_minutes = _as_float_series(df, "total_screen_minutes")
    unlock_count = _as_float_series(df, "unlock_count")
    app_open_count = _as_float_series(df, "app_open_count")
    app_switch_count = _as_float_series(df, "app_switch_count")
    session_count = _as_float_series(df, "session_count")
    short_session_count = _as_float_series(df, "short_session_count")
    average_session_gap_seconds = _as_float_series(df, "average_session_gap_seconds")
    night_usage_minutes = _as_float_series(df, "night_usage_minutes")

    screen_hours = (total_screen_minutes / 60.0).replace(0.0, np.nan)
    safe_sessions = session_count.replace(0.0, np.nan)
    safe_screen_minutes = total_screen_minutes.replace(0.0, np.nan)

    engineered = pd.DataFrame(
        {
            "unlock_intensity": unlock_count / screen_hours,
            "app_switch_intensity": app_switch_count / screen_hours,
            "app_open_intensity": app_open_count / screen_hours,
            "short_session_ratio": short_session_count / safe_sessions,
            "session_intensity": session_count / screen_hours,
            "night_usage_ratio": night_usage_minutes / safe_screen_minutes,
            "session_gap_minutes": average_session_gap_seconds / 60.0,
        },
        index=df.index.copy(),
    )

    engineered = engineered.replace([np.inf, -np.inf], np.nan)
    return engineered[list(ENGINEERED_FEATURES)]


def add_engineered_features(df: pd.DataFrame) -> pd.DataFrame:
    """Return a copy of df with all 7 engineered features appended in canonical order."""
    engineered = compute_engineered_features(df)
    result = df.copy()
    for col in ENGINEERED_FEATURES:
        result[col] = engineered[col]
    return result


def build_feature_matrix(
    df: pd.DataFrame,
    include_engineered: bool = True,
) -> pd.DataFrame:
    """Build an ordered ML input matrix X containing only allowed behavioural features.

    Guarantees that participant identifiers, dates, and target variables are never
    included in X, and replaces any +/-inf values with NaN without fitting any
    imputers or scalers.
    """
    _check_required_columns(df, ORIGINAL_BEHAVIOURAL_FEATURES)

    if include_engineered:
        enriched = add_engineered_features(df)
        selected_columns = list(ALL_ML_FEATURES)
    else:
        enriched = df.copy()
        selected_columns = list(ORIGINAL_BEHAVIOURAL_FEATURES)

    forbidden = {
        PARTICIPANT_GROUP_COLUMN,
        "participant_id",
        "participant_alias",
        DATE_COLUMN,
        *TARGET_COLUMNS,
    }
    assert forbidden.isdisjoint(selected_columns)

    X = pd.DataFrame(index=enriched.index.copy())
    for col in selected_columns:
        X[col] = _as_float_series(enriched, col)

    X = X.replace([np.inf, -np.inf], np.nan)
    return X[selected_columns]
