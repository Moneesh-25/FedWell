"""Unit tests for FedWell multi-output baseline model factories."""

from __future__ import annotations

from pathlib import Path
import sys

import numpy as np
import pandas as pd
import pytest
from sklearn.dummy import DummyRegressor
from sklearn.ensemble import RandomForestRegressor
from sklearn.linear_model import Ridge
from sklearn.pipeline import Pipeline

ML_ROOT = Path(__file__).resolve().parent.parent
ML_SRC = ML_ROOT / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from config import (  # noqa: E402
    DUMMY_REGRESSOR_PARAMS,
    RANDOM_FOREST_PARAMS,
    RIDGE_REGRESSION_PARAMS,
    TARGET_COLUMNS,
)
from feature_engineering import build_feature_matrix  # noqa: E402
from model_factory import (  # noqa: E402
    create_all_baseline_models,
    create_baseline_model,
    create_dummy_regressor,
    create_random_forest_pipeline,
    create_ridge_pipeline,
)


def _synthetic_Xy(n_rows: int = 4) -> tuple[pd.DataFrame, pd.DataFrame]:
    rows = []
    for i in range(n_rows):
        rows.append(
            {
                "participant_code": f"SYNTH-{i:02d}",
                "local_date": f"2026-12-1{i + 1}",
                "total_screen_minutes": 60 + i * 30,
                "unlock_count": 10 + i * 5,
                "app_open_count": 20 + i * 10,
                "app_switch_count": 15 + i * 8,
                "unique_apps_used": 5 + i,
                "session_count": 4 + i,
                "average_session_seconds": 600.0 + i * 60.0,
                "longest_session_seconds": 1200 + i * 100,
                "short_session_count": 1 + (i % 2),
                "average_session_gap_seconds": 200.0 + i * 40.0,
                "night_usage_minutes": 10 + i * 5,
                "habitual_checking_score": 1 + (i % 5),
                "perceived_overuse_score": 2 + (i % 4),
                "state_fomo_score": 1 + ((i * 2) % 5),
            }
        )
    df = pd.DataFrame(rows)
    return build_feature_matrix(df), df[list(TARGET_COLUMNS)].copy()


def test_factories_return_fresh_instances() -> None:
    d1, d2 = create_dummy_regressor(), create_dummy_regressor()
    r1, r2 = create_ridge_pipeline(), create_ridge_pipeline()
    f1, f2 = create_random_forest_pipeline(), create_random_forest_pipeline()

    assert d1 is not d2
    assert r1 is not r2
    assert f1 is not f2

    suite_a = create_all_baseline_models()
    suite_b = create_all_baseline_models()
    assert list(suite_a.keys()) == ["Dummy Regressor", "Ridge Regression", "Random Forest"]
    for key in suite_a:
        assert suite_a[key] is not suite_b[key]


def test_factory_hyperparameters_and_preprocessing_match_config() -> None:
    dummy = create_dummy_regressor()
    assert isinstance(dummy, DummyRegressor)
    assert dummy.strategy == DUMMY_REGRESSOR_PARAMS["strategy"]

    ridge = create_ridge_pipeline()
    assert isinstance(ridge, Pipeline)
    assert list(ridge.named_steps.keys()) == ["feature_validator", "imputer", "scaler", "regressor"]
    assert isinstance(ridge.named_steps["regressor"], Ridge)
    assert ridge.named_steps["regressor"].alpha == RIDGE_REGRESSION_PARAMS["alpha"]

    rf = create_random_forest_pipeline()
    assert isinstance(rf, Pipeline)
    assert list(rf.named_steps.keys()) == ["feature_validator", "imputer", "regressor"]
    assert isinstance(rf.named_steps["regressor"], RandomForestRegressor)
    reg = rf.named_steps["regressor"]
    assert reg.n_estimators == RANDOM_FOREST_PARAMS["n_estimators"]
    assert reg.max_depth == RANDOM_FOREST_PARAMS["max_depth"]
    assert reg.random_state == RANDOM_FOREST_PARAMS["random_state"]
    assert reg.n_jobs == RANDOM_FOREST_PARAMS["n_jobs"]


def test_multi_output_prediction_shapes_for_all_baselines() -> None:
    X, y = _synthetic_Xy(n_rows=5)
    X_train, y_train = X.iloc[:4], y.iloc[:4]
    X_test = X.iloc[4:]

    for name, model in create_all_baseline_models().items():
        model.fit(X_train, y_train)
        preds = np.asarray(model.predict(X_test), dtype=float)
        assert preds.shape == (1, len(TARGET_COLUMNS)), f"Unexpected shape for {name}: {preds.shape}"
        assert np.isfinite(preds).all()


def test_unknown_model_key_raises_value_error() -> None:
    with pytest.raises(ValueError, match="Unsupported model key"):
        create_baseline_model("unknown_model")
