"""Unit and optional integration tests for FedWell training pipeline and CLI."""

from __future__ import annotations

import json
from pathlib import Path
import sys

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
    RANDOM_SEED,
    TARGET_COLUMNS,
)
from feature_engineering import build_feature_matrix  # noqa: E402
from predict import predict_from_artifact  # noqa: E402
import train as train_module  # noqa: E402


def _synthetic_training_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "participant_code": "SYNTH-SECRET-P01",
                "local_date": "2026-12-10",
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
                "habitual_checking_score": 4,
                "perceived_overuse_score": 4,
                "state_fomo_score": 3,
            },
            {
                "participant_code": "SYNTH-SECRET-P02",
                "local_date": "2026-12-10",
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
                "habitual_checking_score": 2,
                "perceived_overuse_score": 2,
                "state_fomo_score": 1,
            },
            {
                "participant_code": "SYNTH-SECRET-P03",
                "local_date": "2026-12-11",
                "total_screen_minutes": 240,
                "unlock_count": 48,
                "app_open_count": 100,
                "app_switch_count": 75,
                "unique_apps_used": 14,
                "session_count": 16,
                "average_session_seconds": 900.0,
                "longest_session_seconds": 2400,
                "short_session_count": 5,
                "average_session_gap_seconds": 180.0,
                "night_usage_minutes": 60,
                "habitual_checking_score": 5,
                "perceived_overuse_score": 4,
                "state_fomo_score": 4,
            },
            {
                "participant_code": "SYNTH-SECRET-P01",
                "local_date": "2026-12-11",
                "total_screen_minutes": 120,
                "unlock_count": 20,
                "app_open_count": 45,
                "app_switch_count": 30,
                "unique_apps_used": 8,
                "session_count": 8,
                "average_session_seconds": 900.0,
                "longest_session_seconds": 1800,
                "short_session_count": 2,
                "average_session_gap_seconds": 300.0,
                "night_usage_minutes": 15,
                "habitual_checking_score": 3,
                "perceived_overuse_score": 2,
                "state_fomo_score": 2,
            },
        ]
    )


def _write_synthetic_csv(tmp_path: Path, df: pd.DataFrame | None = None) -> Path:
    csv_path = tmp_path / "synthetic_records.csv"
    (_synthetic_training_df() if df is None else df).to_csv(csv_path, index=False)
    return csv_path


def test_end_to_end_training_and_artifact_metadata(tmp_path: Path) -> None:
    csv_path = _write_synthetic_csv(tmp_path)
    out_dir = tmp_path / "run_out"

    exit_code = train_module.main(["--input", str(csv_path), "--output-dir", str(out_dir)])
    assert exit_code == 0

    detailed_csv = out_dir / "results" / "baseline_detailed_results.csv"
    summary_csv = out_dir / "results" / "baseline_summary.csv"
    assert detailed_csv.exists()
    assert summary_csv.exists()
    assert "SYNTH-SECRET" not in detailed_csv.read_text(encoding="utf-8")
    assert "SYNTH-SECRET" not in summary_csv.read_text(encoding="utf-8")

    for model_key in train_module.SUPPORTED_MODEL_KEYS:
        artifact_path = out_dir / "models" / f"{model_key}.joblib"
        assert artifact_path.exists()
        artifact = joblib.load(artifact_path)

        assert tuple(artifact["feature_names"]) == ALL_ML_FEATURES
        assert tuple(artifact["target_names"]) == TARGET_COLUMNS
        assert artifact["training_record_count"] == 4
        assert artifact["training_participant_count"] == 3
        assert artifact["artifact_schema_version"] == ARTIFACT_SCHEMA_VERSION
        assert artifact["feature_engineering_version"] == FEATURE_ENGINEERING_VERSION
        assert artifact["random_seed"] == RANDOM_SEED
        assert artifact["prototype_only"] is True
        assert artifact["training_timestamp_utc"].endswith("+00:00")
        assert set(artifact["dependency_versions"]) == {
            "python",
            "numpy",
            "pandas",
            "scikit_learn",
            "joblib",
        }

        metadata_only = {k: v for k, v in artifact.items() if k != "model"}
        serialized_meta = json.dumps(metadata_only)
        assert "SYNTH-SECRET" not in serialized_meta
        assert "2026-12-10" not in serialized_meta
        assert "oof_predictions" not in artifact


def test_dataset_validation_failure_aborts_before_writing_outputs(tmp_path: Path) -> None:
    bad_df = _synthetic_training_df()
    bad_df.loc[0, "habitual_checking_score"] = 99
    csv_path = _write_synthetic_csv(tmp_path, bad_df)
    out_dir = tmp_path / "bad_run"

    with pytest.raises(ValueError, match="Dataset validation failed"):
        train_module.train_and_save(csv_path, out_dir)

    assert not (out_dir / "models").exists()
    assert not (out_dir / "results").exists()

    cli_exit = train_module.main(["--input", str(csv_path), "--output-dir", str(out_dir)])
    assert cli_exit == 1


def test_overwrite_protection_and_selective_model_training(tmp_path: Path) -> None:
    csv_path = _write_synthetic_csv(tmp_path)
    out_dir = tmp_path / "selective_out"

    first = train_module.train_and_save(
        csv_path,
        out_dir,
        selected_models=["ridge_regression"],
        overwrite=False,
    )
    ridge_path = first.artifact_paths["ridge_regression"]
    original_bytes = ridge_path.read_bytes()
    assert not (out_dir / "models" / "dummy_regressor.joblib").exists()

    with pytest.raises(FileExistsError, match="overwrite"):
        train_module.train_and_save(
            csv_path,
            out_dir,
            selected_models=["ridge_regression"],
            overwrite=False,
        )
    assert ridge_path.read_bytes() == original_bytes
    assert train_module.main(
        ["--input", str(csv_path), "--output-dir", str(out_dir), "--models", "ridge_regression"]
    ) == 1

    second = train_module.train_and_save(
        csv_path,
        out_dir,
        selected_models=["ridge_regression"],
        overwrite=True,
    )
    assert second.artifact_paths["ridge_regression"].exists()


def test_training_reproducibility_and_feature_consistency_with_inference(tmp_path: Path) -> None:
    csv_path = _write_synthetic_csv(tmp_path)
    run_a = train_module.train_and_save(csv_path, tmp_path / "run_a")
    run_b = train_module.train_and_save(csv_path, tmp_path / "run_b")

    pd.testing.assert_frame_equal(run_a.detailed_metrics, run_b.detailed_metrics)
    pd.testing.assert_frame_equal(run_a.summary_metrics, run_b.summary_metrics)

    sample_input = _synthetic_training_df().drop(
        columns=["participant_code", "local_date", *TARGET_COLUMNS]
    )
    X_expected = build_feature_matrix(sample_input)

    for key in train_module.SUPPORTED_MODEL_KEYS:
        art_a = joblib.load(run_a.artifact_paths[key])
        art_b = joblib.load(run_b.artifact_paths[key])

        assert list(art_a["feature_names"]) == list(X_expected.columns)
        pred_a = predict_from_artifact(art_a, sample_input).predictions
        pred_b = predict_from_artifact(art_b, sample_input).predictions
        pd.testing.assert_frame_equal(pred_a, pred_b)

        direct_preds = art_a["model"].predict(X_expected)
        np.testing.assert_allclose(pred_a.to_numpy(), direct_preds, rtol=1e-12, atol=1e-12)


def test_optional_local_dataset_training_equivalence(tmp_path: Path) -> None:
    """Optional check verifying train.py reproduces Phase 2 baseline metrics locally."""
    dataset_path = ML_ROOT / "data" / "raw" / "daily_records.csv"
    if not dataset_path.exists():
        pytest.skip("Local raw dataset not present; skipping optional local training equivalence test.")

    out_dir = tmp_path / "local_verify"
    result = train_module.train_and_save(dataset_path, out_dir, overwrite=False)

    assert result.training_record_count == 4
    assert result.training_participant_count == 3

    expected_summary = {
        "Dummy Regressor": (0.7222222222222222, 0.8901211347958386),
        "Random Forest": (0.7733333333333334, 0.8859195290866006),
        "Ridge Regression": (1.1975461487977294, 1.6562087777965187),
    }
    for model_name, (exp_mae, exp_rmse) in expected_summary.items():
        assert result.summary_metrics.loc[model_name, "MAE"] == pytest.approx(exp_mae, rel=1e-6)
        assert result.summary_metrics.loc[model_name, "RMSE"] == pytest.approx(exp_rmse, rel=1e-6)

    baseline_summary_path = ML_ROOT / "results" / "baseline_summary.csv"
    if baseline_summary_path.exists():
        existing_summary = pd.read_csv(baseline_summary_path).set_index("Model")[["MAE", "RMSE"]]
        pd.testing.assert_frame_equal(
            result.summary_metrics[["MAE", "RMSE"]],
            existing_summary.loc[result.summary_metrics.index, ["MAE", "RMSE"]],
            rtol=1e-12,
            atol=1e-12,
        )


def test_training_and_evaluation_preserve_fractional_targets(tmp_path: Path) -> None:
    df = _synthetic_training_df()
    df["habitual_checking_score"] = [2.0000, 2.3333, 3.3333, 3.6667]
    df["perceived_overuse_score"] = [4.6667, 1.3333, 2.6667, 1.0000]
    df["state_fomo_score"] = [1.6667, 5.0000, 3.3333, 2.3333]

    csv_path = _write_synthetic_csv(tmp_path, df)
    out_dir = tmp_path / "fractional_run"

    result = train_module.train_and_save(csv_path, out_dir, overwrite=False)
    assert result.training_record_count == 4
    assert result.training_participant_count == 3

    # Check DummyRegressor retains exact fractional target means after full-dataset refit
    dummy_art = joblib.load(result.artifact_paths["dummy_regressor"])
    sample = df.drop(columns=["participant_code", "local_date", *TARGET_COLUMNS]).iloc[[0]]
    pred_df = predict_from_artifact(dummy_art, sample).predictions

    expected_means = df[list(TARGET_COLUMNS)].mean()
    for target in TARGET_COLUMNS:
        assert pred_df.loc[0, target] == pytest.approx(float(expected_means[target]), abs=1e-12)
