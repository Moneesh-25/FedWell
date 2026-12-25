"""Participant-aware LeaveOneGroupOut cross-validation for FedWell baselines.

Strictly separates participant groups across folds, clones estimators independently
for every fold so preprocessing only ever sees training data, and preserves exact
out-of-fold row ordering without logging participant IDs or individual predictions.
"""

from __future__ import annotations

from collections.abc import Mapping, Sequence
from dataclasses import dataclass

import numpy as np
import pandas as pd
from sklearn.base import BaseEstimator, clone
from sklearn.metrics import mean_absolute_error, root_mean_squared_error
from sklearn.model_selection import LeaveOneGroupOut

if __package__:
    from .config import DATE_COLUMN, PARTICIPANT_GROUP_COLUMN, TARGET_COLUMNS
else:
    from config import DATE_COLUMN, PARTICIPANT_GROUP_COLUMN, TARGET_COLUMNS  # type: ignore[no-redef]


@dataclass(frozen=True)
class EvaluationResult:
    """Structured participant-aware LeaveOneGroupOut evaluation output."""

    model_name: str
    per_target_metrics: pd.DataFrame
    mean_mae: float
    mean_rmse: float
    oof_predictions: pd.DataFrame
    n_folds: int
    n_samples: int
    n_groups: int


def _validate_evaluation_inputs(
    X: pd.DataFrame,
    y: pd.DataFrame,
    groups: pd.Series,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.Series]:
    if not isinstance(X, pd.DataFrame):
        raise TypeError("X must be a pandas DataFrame.")
    if not isinstance(y, pd.DataFrame):
        raise TypeError("y must be a pandas DataFrame.")
    if not isinstance(groups, pd.Series):
        raise TypeError("groups must be a pandas Series.")

    if len(X) == 0:
        raise ValueError("Cannot evaluate model on an empty dataset (0 rows).")
    if len(X) != len(y) or len(X) != len(groups):
        raise ValueError(
            f"Input length mismatch: len(X)={len(X)}, len(y)={len(y)}, len(groups)={len(groups)}."
        )
    if not X.index.equals(y.index) or not X.index.equals(groups.index):
        raise ValueError("Input indices for X, y, and groups must match exactly.")

    forbidden_input_cols = {
        PARTICIPANT_GROUP_COLUMN,
        "participant_id",
        "participant_alias",
        DATE_COLUMN,
        *TARGET_COLUMNS,
        *y.columns,
    }
    leaked = [col for col in X.columns if col in forbidden_input_cols]
    if leaked:
        raise ValueError(
            f"X contains forbidden identifier, date, or target column(s): {', '.join(leaked)}"
        )

    if y.shape[1] == 0:
        raise ValueError("y must contain at least one target column.")

    try:
        y_numeric = y.astype(float)
    except (TypeError, ValueError) as exc:
        raise ValueError("All target columns in y must be numeric.") from exc

    if y_numeric.isna().any().any() or not np.isfinite(y_numeric.to_numpy()).all():
        raise ValueError("Target matrix y contains missing or non-finite values.")

    if groups.isna().any() or (groups.astype(str).str.strip() == "").any():
        raise ValueError("groups contains missing or blank participant identifiers.")

    n_groups = int(groups.nunique())
    if n_groups < 2:
        raise ValueError(
            f"LeaveOneGroupOut requires at least 2 distinct participant groups; found {n_groups}."
        )

    return X.copy(), y_numeric.copy(), groups.astype(str).str.strip()


def evaluate_model(
    estimator: BaseEstimator,
    model_name: str,
    X: pd.DataFrame,
    y: pd.DataFrame,
    groups: pd.Series,
) -> EvaluationResult:
    """Evaluate an estimator via participant-grouped LeaveOneGroupOut CV."""
    X_work, y_work, groups_work = _validate_evaluation_inputs(X, y, groups)
    target_names = list(y_work.columns)
    y_array = y_work.to_numpy(dtype=float)

    logo = LeaveOneGroupOut()
    oof_array = np.full(y_array.shape, np.nan, dtype=float)
    n_folds = 0

    for train_idx, test_idx in logo.split(X_work, y_array, groups_work):
        n_folds += 1
        train_groups = set(groups_work.iloc[train_idx])
        test_groups = set(groups_work.iloc[test_idx])
        if not train_groups.isdisjoint(test_groups):
            raise RuntimeError("Participant overlap detected between train and test folds.")
        if not set(train_idx.tolist()).isdisjoint(set(test_idx.tolist())):
            raise RuntimeError("Row index overlap detected between train and test folds.")

        X_train = X_work.iloc[train_idx]
        X_test = X_work.iloc[test_idx]
        y_train = y_work.iloc[train_idx]

        fold_model = clone(estimator)
        fold_model.fit(X_train, y_train)
        fold_pred = np.asarray(fold_model.predict(X_test), dtype=float)

        if fold_pred.ndim == 1 and y_array.shape[1] == 1:
            fold_pred = fold_pred.reshape(-1, 1)

        if fold_pred.shape != (len(test_idx), y_array.shape[1]):
            raise ValueError(
                f"Unexpected prediction shape {fold_pred.shape}; "
                f"expected {(len(test_idx), y_array.shape[1])}."
            )
        if not np.isfinite(fold_pred).all():
            raise ValueError(f"Model '{model_name}' produced non-finite predictions in fold {n_folds}.")

        oof_array[test_idx] = fold_pred

    if not np.isfinite(oof_array).all():
        raise RuntimeError(
            f"Out-of-fold predictions for '{model_name}' remain incomplete or non-finite."
        )

    rows: list[dict[str, object]] = []
    for idx, target in enumerate(target_names):
        mae = float(mean_absolute_error(y_array[:, idx], oof_array[:, idx]))
        rmse = float(root_mean_squared_error(y_array[:, idx], oof_array[:, idx]))
        rows.append(
            {
                "Model": model_name,
                "Target": target,
                "MAE": mae,
                "RMSE": rmse,
            }
        )

    per_target_df = pd.DataFrame(rows)
    oof_df = pd.DataFrame(oof_array, index=y_work.index.copy(), columns=target_names)

    return EvaluationResult(
        model_name=model_name,
        per_target_metrics=per_target_df,
        mean_mae=float(per_target_df["MAE"].mean()),
        mean_rmse=float(per_target_df["RMSE"].mean()),
        oof_predictions=oof_df,
        n_folds=n_folds,
        n_samples=len(X_work),
        n_groups=int(groups_work.nunique()),
    )


def evaluate_models(
    models: Mapping[str, BaseEstimator] | Sequence[tuple[str, BaseEstimator]],
    X: pd.DataFrame,
    y: pd.DataFrame,
    groups: pd.Series,
) -> tuple[pd.DataFrame, pd.DataFrame, dict[str, EvaluationResult]]:
    """Evaluate multiple models and return detailed, summary, and structured results."""
    items = list(models.items()) if isinstance(models, Mapping) else list(models)
    if not items:
        raise ValueError("models must contain at least one (name, estimator) entry.")

    results_by_model: dict[str, EvaluationResult] = {}
    detailed_frames: list[pd.DataFrame] = []

    for model_name, estimator in items:
        result = evaluate_model(estimator, model_name, X, y, groups)
        results_by_model[model_name] = result
        detailed_frames.append(result.per_target_metrics)

    detailed_df = pd.concat(detailed_frames, ignore_index=True)
    summary_df = (
        detailed_df.groupby("Model", sort=False)[["MAE", "RMSE"]]
        .mean()
        .sort_values("MAE")
    )
    return detailed_df, summary_df, results_by_model
