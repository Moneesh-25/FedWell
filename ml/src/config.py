"""Centralized configuration constants for the FedWell ML research workspace."""

from __future__ import annotations

from dataclasses import dataclass
from types import MappingProxyType
from typing import Mapping

# Reproducibility and artifact versioning
RANDOM_SEED: int = 42
ARTIFACT_SCHEMA_VERSION: str = "1.0.0"
FEATURE_ENGINEERING_VERSION: str = "1.0.0"

# Dataset identifiers and grouping metadata (never used as ML inputs)
PARTICIPANT_GROUP_COLUMN: str = "participant_code"
DATE_COLUMN: str = "local_date"
METADATA_COLUMNS: tuple[str, ...] = (
    PARTICIPANT_GROUP_COLUMN,
    DATE_COLUMN,
)

# Original 11 behavioural and session features extracted from daily_records
ORIGINAL_BEHAVIOURAL_FEATURES: tuple[str, ...] = (
    "total_screen_minutes",
    "unlock_count",
    "app_open_count",
    "app_switch_count",
    "unique_apps_used",
    "session_count",
    "average_session_seconds",
    "longest_session_seconds",
    "short_session_count",
    "average_session_gap_seconds",
    "night_usage_minutes",
)

# 7 row-wise engineered behavioural features
ENGINEERED_FEATURES: tuple[str, ...] = (
    "unlock_intensity",
    "app_switch_intensity",
    "app_open_intensity",
    "short_session_ratio",
    "session_intensity",
    "night_usage_ratio",
    "session_gap_minutes",
)

# Ordered 18 ML input features
ALL_ML_FEATURES: tuple[str, ...] = ORIGINAL_BEHAVIOURAL_FEATURES + ENGINEERED_FEATURES

# 3 self-reported psychological target variables
TARGET_COLUMNS: tuple[str, ...] = (
    "habitual_checking_score",
    "perceived_overuse_score",
    "state_fomo_score",
)

# All required columns expected in exported public.ml_dataset tables
REQUIRED_DATASET_COLUMNS: tuple[str, ...] = (
    PARTICIPANT_GROUP_COLUMN,
    DATE_COLUMN,
    *ORIGINAL_BEHAVIOURAL_FEATURES,
    *TARGET_COLUMNS,
)

# Schema validation bounds
MAX_DAILY_SCREEN_MINUTES: int = 1440
MAX_NIGHT_USAGE_MINUTES: int = 420
MIN_QUESTIONNAIRE_SCORE: int = 1
MAX_QUESTIONNAIRE_SCORE: int = 5

# Preprocessing defaults (fitted strictly inside CV training folds)
IMPUTER_STRATEGY: str = "median"

# Baseline model hyperparameters
DUMMY_REGRESSOR_PARAMS: Mapping[str, object] = MappingProxyType(
    {
        "strategy": "mean",
    }
)

RIDGE_REGRESSION_PARAMS: Mapping[str, object] = MappingProxyType(
    {
        "alpha": 1.0,
    }
)

RANDOM_FOREST_PARAMS: Mapping[str, object] = MappingProxyType(
    {
        "n_estimators": 100,
        "max_depth": 5,
        "random_state": RANDOM_SEED,
        "n_jobs": -1,
    }
)


@dataclass(frozen=True)
class BaselineModelSpec:
    """Metadata and hyperparameter specification for a centralized baseline model."""

    key: str
    display_name: str
    requires_scaling: bool
    params: Mapping[str, object]


BASELINE_MODEL_SPECS: tuple[BaselineModelSpec, ...] = (
    BaselineModelSpec(
        key="dummy_regressor",
        display_name="Dummy Regressor",
        requires_scaling=False,
        params=DUMMY_REGRESSOR_PARAMS,
    ),
    BaselineModelSpec(
        key="ridge_regression",
        display_name="Ridge Regression",
        requires_scaling=True,
        params=RIDGE_REGRESSION_PARAMS,
    ),
    BaselineModelSpec(
        key="random_forest",
        display_name="Random Forest",
        requires_scaling=False,
        params=RANDOM_FOREST_PARAMS,
    ),
)
