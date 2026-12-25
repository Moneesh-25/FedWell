"""Unit tests for FedWell local experimental inference engine and CLI."""

from __future__ import annotations

import json
from pathlib import Path
import sys
from typing import Any

import joblib
import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
ML_SRC = ML_ROOT / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from config import (  # noqa: E402
    ALL_ML_FEATURES,
    ARTIFACT_SCHEMA_VERSION,
    FEATURE_ENGINEERING_VERSION,
    ORIGINAL_BEHAVIOURAL_FEATURES,
    TARGET_COLUMNS,
)
from feature_engineering import build_feature_matrix  # noqa: E402
from model_factory import create_baseline_model  # noqa: E402
import predict as predict_module  # noqa: E402
import train as train_module  # noqa: E402


def _synthetic_behavioural_batch() -> list[dict[str, Any]]:
    return [
        {
            "total_screen_minutes": 180,
            "unlock_count": 30,
            "app_open_count": 70,
            "app_switch_count": 50,
            "unique_apps_used": 11,
            "session_count": 10,
            "average_session_seconds": 1080.0,
            "longest_session_seconds": 2100,
            "short_session_count": 2,
            "average_session_gap_seconds": 240.0,
            "night_usage_minutes": 40,
        },
        {
            "total_screen_minutes": 90,
            "unlock_count": 15,
            "app_open_count": 35,
            "app_switch_count": 20,
            "unique_apps_used": 7,
            "session_count": 6,
            "average_session_seconds": 900.0,
            "longest_session_seconds": 1500,
            "short_session_count": 1,
            "average_session_gap_seconds": 360.0,
            "night_usage_minutes": 10,
        },
    ]


def _trained_artifact(model_key: str = "ridge_regression") -> dict[str, Any]:
    rows = []
    targets = []
    for i, base in enumerate(_synthetic_behavioural_batch()):
        rows.append(base)
        targets.append(
            {
                "habitual_checking_score": 2.0 + i * 2.0,
                "perceived_overuse_score": 1.0 + i * 2.0,
                "state_fomo_score": 3.0 + i,
            }
        )
    raw_df = pd.DataFrame(rows)
    X = build_feature_matrix(raw_df)
    y = pd.DataFrame(targets)
    model = create_baseline_model(model_key)
    model.fit(X, y)
    return train_module._build_artifact_payload(
        fitted_model=model,
        model_key=model_key,
        model_name="Ridge Regression" if model_key == "ridge_regression" else model_key,
        record_count=len(X),
        participant_count=2,
        trained_at_utc="2026-12-25T00:00:00+00:00",
    )


class _FixedPredictionModel:
    def __init__(self, values: np.ndarray) -> None:
        self._values = values

    def predict(self, X: pd.DataFrame) -> np.ndarray:
        return np.tile(self._values, (len(X), 1))


def test_single_and_batch_inference_without_targets_or_participant_ids(tmp_path: Path) -> None:
    artifact = _trained_artifact("random_forest")
    artifact_path = tmp_path / "rf.joblib"
    joblib.dump(artifact, artifact_path)

    batch = _synthetic_behavioural_batch()
    assert set(batch[0].keys()) == set(ORIGINAL_BEHAVIOURAL_FEATURES)

    single_result = predict_module.predict_from_file(artifact_path, batch[0])
    assert single_result.predictions.shape == (1, len(TARGET_COLUMNS))
    assert list(single_result.predictions.columns) == list(TARGET_COLUMNS)
    assert single_result.experimental is True
    assert single_result.clinical_use_allowed is False
    assert "non-clinical" in single_result.disclaimer.lower()
    assert np.isfinite(single_result.predictions.to_numpy()).all()

    batch_result = predict_module.predict_from_file(artifact_path, batch)
    assert batch_result.predictions.shape == (2, len(TARGET_COLUMNS))
    np.testing.assert_allclose(
        single_result.predictions.to_numpy()[0],
        batch_result.predictions.to_numpy()[0],
        rtol=1e-12,
        atol=1e-12,
    )


def test_inference_preserves_canonical_feature_order_on_shuffled_columns() -> None:
    artifact = _trained_artifact("ridge_regression")
    df_canonical = pd.DataFrame(_synthetic_behavioural_batch())
    df_shuffled = df_canonical[list(reversed(df_canonical.columns))].copy()

    res_canonical = predict_module.predict_from_artifact(artifact, df_canonical)
    res_shuffled = predict_module.predict_from_artifact(artifact, df_shuffled)

    pd.testing.assert_frame_equal(res_canonical.predictions, res_shuffled.predictions)


def test_missing_required_features_raise_clear_error() -> None:
    artifact = _trained_artifact("ridge_regression")
    incomplete = dict(_synthetic_behavioural_batch()[0])
    del incomplete["unlock_count"]

    with pytest.raises(ValueError, match="unlock_count"):
        predict_module.predict_from_artifact(artifact, incomplete)


def test_invalid_artifact_schema_and_versions_are_rejected(tmp_path: Path) -> None:
    valid = _trained_artifact("dummy_regressor")

    missing_key = dict(valid)
    del missing_key["prototype_only"]
    with pytest.raises(ValueError, match="prototype_only"):
        predict_module.validate_artifact(missing_key)

    wrong_schema = dict(valid)
    wrong_schema["artifact_schema_version"] = "9.9.9"
    with pytest.raises(ValueError, match="artifact_schema_version"):
        predict_module.validate_artifact(wrong_schema)

    wrong_fe = dict(valid)
    wrong_fe["feature_engineering_version"] = "0.0.1"
    with pytest.raises(ValueError, match="feature_engineering_version"):
        predict_module.validate_artifact(wrong_fe)

    wrong_features = dict(valid)
    wrong_features["feature_names"] = list(reversed(ALL_ML_FEATURES))
    with pytest.raises(ValueError, match="feature_names"):
        predict_module.validate_artifact(wrong_features)

    wrong_targets = dict(valid)
    wrong_targets["target_names"] = list(reversed(TARGET_COLUMNS))
    with pytest.raises(ValueError, match="target_names"):
        predict_module.validate_artifact(wrong_targets)

    non_prototype = dict(valid)
    non_prototype["prototype_only"] = False
    with pytest.raises(ValueError, match="prototype_only=True"):
        predict_module.validate_artifact(non_prototype)

    bad_path = tmp_path / "not_a_dict.joblib"
    joblib.dump(["bad"], bad_path)
    with pytest.raises(ValueError, match="dictionary payload"):
        predict_module.load_trusted_artifact(bad_path)


def test_out_of_range_predictions_are_flagged_not_silently_clipped() -> None:
    artifact = {
        "model": _FixedPredictionModel(np.array([0.4, 3.2, 5.8])),
        "model_name": "Mock Unbounded Regressor",
        "feature_names": list(ALL_ML_FEATURES),
        "target_names": list(TARGET_COLUMNS),
        "artifact_schema_version": ARTIFACT_SCHEMA_VERSION,
        "feature_engineering_version": FEATURE_ENGINEERING_VERSION,
        "prototype_only": True,
    }

    result = predict_module.predict_from_artifact(artifact, _synthetic_behavioural_batch()[0])
    assert result.predictions.loc[0, "habitual_checking_score"] == pytest.approx(0.4)
    assert result.predictions.loc[0, "perceived_overuse_score"] == pytest.approx(3.2)
    assert result.predictions.loc[0, "state_fomo_score"] == pytest.approx(5.8)

    assert result.any_out_of_range is True
    assert bool(result.out_of_range_flags.loc[0, "habitual_checking_score_out_of_range"]) is True
    assert bool(result.out_of_range_flags.loc[0, "perceived_overuse_score_out_of_range"]) is False
    assert bool(result.out_of_range_flags.loc[0, "state_fomo_score_out_of_range"]) is True
    assert bool(result.out_of_range_flags.loc[0, "any_out_of_range"]) is True


def test_non_finite_and_bad_shape_predictions_are_rejected() -> None:
    nan_artifact = {
        "model": _FixedPredictionModel(np.array([1.0, np.nan, 3.0])),
        "model_name": "Bad NaN Model",
        "feature_names": list(ALL_ML_FEATURES),
        "target_names": list(TARGET_COLUMNS),
        "artifact_schema_version": ARTIFACT_SCHEMA_VERSION,
        "feature_engineering_version": FEATURE_ENGINEERING_VERSION,
        "prototype_only": True,
    }
    with pytest.raises(ValueError, match="non-finite"):
        predict_module.predict_from_artifact(nan_artifact, _synthetic_behavioural_batch()[0])

    bad_shape_artifact = {
        "model": _FixedPredictionModel(np.array([1.0, 2.0])),
        "model_name": "Bad Shape Model",
        "feature_names": list(ALL_ML_FEATURES),
        "target_names": list(TARGET_COLUMNS),
        "artifact_schema_version": ARTIFACT_SCHEMA_VERSION,
        "feature_engineering_version": FEATURE_ENGINEERING_VERSION,
        "prototype_only": True,
    }
    with pytest.raises(ValueError, match="Unexpected prediction shape"):
        predict_module.predict_from_artifact(bad_shape_artifact, _synthetic_behavioural_batch()[0])


def test_predict_cli_json_roundtrip(tmp_path: Path) -> None:
    artifact_path = tmp_path / "ridge.joblib"
    joblib.dump(_trained_artifact("ridge_regression"), artifact_path)

    input_json = tmp_path / "input.json"
    input_json.write_text(json.dumps(_synthetic_behavioural_batch()[0]), encoding="utf-8")
    output_json = tmp_path / "preds_out.json"

    exit_code = predict_module.main(
        ["--model", str(artifact_path), "--input", str(input_json), "--output", str(output_json)]
    )
    assert exit_code == 0
    payload = json.loads(output_json.read_text(encoding="utf-8"))
    assert payload["status"] == "experimental_prototype_only"
    assert payload["clinical_use_allowed"] is False
    assert payload["record_count"] == 1
    assert set(payload["results"][0]["predictions"].keys()) == set(TARGET_COLUMNS)
