"""Unit and optional integration tests for participant-aware FedWell evaluation."""

from __future__ import annotations

from pathlib import Path
import sys

import numpy as np
import pandas as pd
import pytest
from sklearn.base import BaseEstimator, RegressorMixin
from sklearn.dummy import DummyRegressor
from sklearn.ensemble import RandomForestRegressor
from sklearn.impute import SimpleImputer
from sklearn.linear_model import Ridge
from sklearn.metrics import mean_absolute_error, root_mean_squared_error
from sklearn.model_selection import LeaveOneGroupOut
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler

ML_ROOT = Path(__file__).resolve().parent.parent
ML_SRC = ML_ROOT / "src"
if str(ML_SRC) not in sys.path:
    sys.path.insert(0, str(ML_SRC))

from config import PARTICIPANT_GROUP_COLUMN, RANDOM_SEED, TARGET_COLUMNS  # noqa: E402
from evaluate import EvaluationResult, evaluate_model, evaluate_models  # noqa: E402
from feature_engineering import build_feature_matrix  # noqa: E402
from model_factory import create_all_baseline_models, create_dummy_regressor, create_ridge_pipeline  # noqa: E402
from validate_dataset import load_dataset, validate_dataframe  # noqa: E402


def _synthetic_study_dataframe() -> pd.DataFrame:
    # Interleaved participant rows with custom non-0..N index to verify row alignment
    records = [
        {
            "participant_code": "SYNTH-B",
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
            "participant_code": "SYNTH-A",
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
            "participant_code": "SYNTH-C",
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
            "participant_code": "SYNTH-A",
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
    return pd.DataFrame(records, index=[101, 102, 103, 104])


class _ParticipantIsolationSpy(BaseEstimator, RegressorMixin):
    """Records fitted row indices per fold to verify cloning and zero group overlap."""

    recorded_train_indices: list[tuple[int, ...]] = []

    def fit(self, X: pd.DataFrame, y: pd.DataFrame) -> _ParticipantIsolationSpy:
        self.train_index_ = tuple(X.index.tolist())
        type(self).recorded_train_indices.append(self.train_index_)
        self.mean_ = y.to_numpy(dtype=float).mean(axis=0)
        return self

    def predict(self, X: pd.DataFrame) -> np.ndarray:
        assert set(self.train_index_).isdisjoint(set(X.index.tolist()))
        return np.tile(self.mean_, (len(X), 1))


def test_participant_separation_and_fold_cloning() -> None:
    df = _synthetic_study_dataframe()
    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].copy()

    _ParticipantIsolationSpy.recorded_train_indices = []
    spy = _ParticipantIsolationSpy()
    result = evaluate_model(spy, "Spy", X, y, groups)

    assert isinstance(result, EvaluationResult)
    assert result.n_folds == 3
    assert result.n_groups == 3
    assert result.n_samples == 4
    # Original estimator was cloned, not mutated/fitted directly
    assert not hasattr(spy, "train_index_")
    assert len(_ParticipantIsolationSpy.recorded_train_indices) == 3

    for train_indices in _ParticipantIsolationSpy.recorded_train_indices:
        # Rows 102 and 104 both belong to SYNTH-A; either both are in train or neither is
        has_a_1 = 102 in train_indices
        has_a_2 = 104 in train_indices
        assert has_a_1 == has_a_2


def test_preprocessing_leakage_prevention_during_cv() -> None:
    df = _synthetic_study_dataframe()
    # Give held-out participant SYNTH-C extreme values that would distort scaler/imputer if leaked
    df.loc[103, "total_screen_minutes"] = 1_000_000
    df.loc[103, "unlock_count"] = 500_000

    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].copy()

    ridge = create_ridge_pipeline()
    cv_result = evaluate_model(ridge, "Ridge Regression", X, y, groups)

    # Fit manually excluding SYNTH-C completely; predictions for SYNTH-C must match identically
    non_c_mask = groups != "SYNTH-C"
    manual_ridge = create_ridge_pipeline()
    manual_ridge.fit(X.loc[non_c_mask], y.loc[non_c_mask])
    manual_c_pred = manual_ridge.predict(X.loc[[103]])

    np.testing.assert_allclose(cv_result.oof_predictions.loc[[103]].to_numpy(), manual_c_pred, rtol=1e-12, atol=1e-12)


def test_out_of_fold_alignment_and_metric_correctness() -> None:
    df = _synthetic_study_dataframe()
    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].copy()

    result = evaluate_model(create_dummy_regressor(), "Dummy Regressor", X, y, groups)

    assert list(result.oof_predictions.index) == [101, 102, 103, 104]
    assert list(result.oof_predictions.columns) == list(TARGET_COLUMNS)

    # For SYNTH-A (rows 102, 104), training rows are SYNTH-B (101) and SYNTH-C (103)
    expected_a_mean = y.loc[[101, 103]].to_numpy(dtype=float).mean(axis=0)
    np.testing.assert_allclose(result.oof_predictions.loc[102].to_numpy(), expected_a_mean)
    np.testing.assert_allclose(result.oof_predictions.loc[104].to_numpy(), expected_a_mean)

    # Verify per-target and mean MAE/RMSE directly
    for idx, target in enumerate(TARGET_COLUMNS):
        expected_mae = mean_absolute_error(y[target], result.oof_predictions[target])
        expected_rmse = root_mean_squared_error(y[target], result.oof_predictions[target])
        row = result.per_target_metrics.iloc[idx]
        assert row["Target"] == target
        assert row["MAE"] == pytest.approx(expected_mae)
        assert row["RMSE"] == pytest.approx(expected_rmse)

    assert result.mean_mae == pytest.approx(result.per_target_metrics["MAE"].mean())
    assert result.mean_rmse == pytest.approx(result.per_target_metrics["RMSE"].mean())


def test_invalid_inputs_and_insufficient_groups_raise_errors() -> None:
    df = _synthetic_study_dataframe()
    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].copy()

    with pytest.raises(ValueError, match="indices"):
        evaluate_model(create_dummy_regressor(), "Dummy", X, y.reset_index(drop=True), groups)

    with pytest.raises(ValueError, match="length mismatch"):
        evaluate_model(create_dummy_regressor(), "Dummy", X.iloc[:-1], y, groups)

    X_with_group = X.copy()
    X_with_group[PARTICIPANT_GROUP_COLUMN] = groups
    with pytest.raises(ValueError, match="forbidden"):
        evaluate_model(create_dummy_regressor(), "Dummy", X_with_group, y, groups)

    X_with_target = X.copy()
    X_with_target[TARGET_COLUMNS[0]] = y[TARGET_COLUMNS[0]]
    with pytest.raises(ValueError, match="forbidden"):
        evaluate_model(create_dummy_regressor(), "Dummy", X_with_target, y, groups)

    y_missing = y.copy()
    y_missing.iloc[0, 0] = np.nan
    with pytest.raises(ValueError, match="missing or non-finite"):
        evaluate_model(create_dummy_regressor(), "Dummy", X, y_missing, groups)

    single_group = pd.Series(["SYNTH-ONLY"] * len(X), index=X.index)
    with pytest.raises(ValueError, match="at least 2 distinct participant groups"):
        evaluate_model(create_dummy_regressor(), "Dummy", X, y, single_group)

    groups_missing = groups.copy()
    groups_missing.iloc[1] = "  "
    with pytest.raises(ValueError, match="missing or blank"):
        evaluate_model(create_dummy_regressor(), "Dummy", X, y, groups_missing)


def test_reproducibility_across_repeated_runs() -> None:
    df = _synthetic_study_dataframe()
    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].copy()

    detailed_1, summary_1, results_1 = evaluate_models(create_all_baseline_models(), X, y, groups)
    detailed_2, summary_2, results_2 = evaluate_models(create_all_baseline_models(), X, y, groups)

    pd.testing.assert_frame_equal(detailed_1, detailed_2)
    pd.testing.assert_frame_equal(summary_1, summary_2)
    for model_name in results_1:
        pd.testing.assert_frame_equal(
            results_1[model_name].oof_predictions,
            results_2[model_name].oof_predictions,
        )


def test_optional_local_dataset_baseline_equivalence() -> None:
    """Optional integration test verifying equivalence against 02_baseline_models.ipynb."""
    dataset_path = ML_ROOT / "data" / "raw" / "daily_records.csv"
    if not dataset_path.exists():
        pytest.skip("Local raw dataset not present; skipping optional baseline equivalence test.")

    df = load_dataset(dataset_path)
    report = validate_dataframe(df)
    assert report.is_valid

    # Modular Phase 2 pipeline
    X_mod = build_feature_matrix(df)
    y_mod = df[list(TARGET_COLUMNS)].copy()
    groups_mod = df[PARTICIPANT_GROUP_COLUMN].copy()
    mod_detailed, mod_summary, mod_results = evaluate_models(
        create_all_baseline_models(),
        X_mod,
        y_mod,
        groups_mod,
    )

    # Exact inline notebook reference pipeline from 02_baseline_models.ipynb
    work = df.copy()
    participant_mapping = {
        code: f"P-{i:02d}" for i, code in enumerate(sorted(work["participant_code"].unique()), 1)
    }
    work["participant_alias"] = work["participant_code"].map(participant_mapping)
    work = work.drop(columns=["participant_code"])

    screen_hours = work["total_screen_minutes"].replace(0, np.nan) / 60
    session_count = work["session_count"].replace(0, np.nan)
    screen_minutes = work["total_screen_minutes"].replace(0, np.nan)
    work["unlock_intensity"] = work["unlock_count"] / screen_hours
    work["app_switch_intensity"] = work["app_switch_count"] / screen_hours
    work["app_open_intensity"] = work["app_open_count"] / screen_hours
    work["short_session_ratio"] = work["short_session_count"] / session_count
    work["session_intensity"] = work["session_count"] / screen_hours
    work["night_usage_ratio"] = work["night_usage_minutes"] / screen_minutes
    work["session_gap_minutes"] = work["average_session_gap_seconds"] / 60

    feature_columns = list(X_mod.columns)
    target_columns = list(TARGET_COLUMNS)
    X_ref = work[feature_columns].copy().replace([np.inf, -np.inf], np.nan)
    y_ref = work[target_columns].copy()
    groups_ref = work["participant_alias"].copy()

    logo = LeaveOneGroupOut()
    ref_models = {
        "Dummy Regressor": DummyRegressor(strategy="mean"),
        "Ridge Regression": Pipeline(
            [
                ("imputer", SimpleImputer(strategy="median")),
                ("scaler", StandardScaler()),
                ("regressor", Ridge(alpha=1.0)),
            ]
        ),
        "Random Forest": Pipeline(
            [
                ("imputer", SimpleImputer(strategy="median")),
                (
                    "regressor",
                    RandomForestRegressor(
                        n_estimators=100,
                        max_depth=5,
                        random_state=RANDOM_SEED,
                        n_jobs=-1,
                    ),
                ),
            ]
        ),
    }

    ref_frames = []
    ref_preds_by_model: dict[str, np.ndarray] = {}
    for model_name, model in ref_models.items():
        preds = np.full(y_ref.shape, np.nan)
        for train_idx, test_idx in logo.split(X_ref, y_ref, groups_ref):
            model.fit(X_ref.iloc[train_idx], y_ref.iloc[train_idx])
            preds[test_idx] = model.predict(X_ref.iloc[test_idx])
        ref_preds_by_model[model_name] = preds
        for i, target in enumerate(target_columns):
            ref_frames.append(
                {
                    "Model": model_name,
                    "Target": target,
                    "MAE": mean_absolute_error(y_ref.iloc[:, i], preds[:, i]),
                    "RMSE": root_mean_squared_error(y_ref.iloc[:, i], preds[:, i]),
                }
            )

    ref_detailed = pd.DataFrame(ref_frames)
    ref_summary = (
        ref_detailed.groupby("Model")[["MAE", "RMSE"]]
        .mean()
        .sort_values("MAE")
    )

    pd.testing.assert_frame_equal(mod_detailed, ref_detailed, rtol=1e-12, atol=1e-12)
    pd.testing.assert_frame_equal(mod_summary, ref_summary, rtol=1e-12, atol=1e-12)
    for model_name, ref_preds in ref_preds_by_model.items():
        np.testing.assert_allclose(
            mod_results[model_name].oof_predictions.to_numpy(),
            ref_preds,
            rtol=1e-12,
            atol=1e-12,
        )
