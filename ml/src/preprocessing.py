"""Reusable scikit-learn preprocessing factories for the FedWell ML pipeline.

All stateful preprocessing (median imputation and optional feature scaling) is
returned inside unfitted scikit-learn transformers/pipelines so each CV fold
fits strictly on its own training partition without data leakage.
"""

from __future__ import annotations

from typing import Any

import numpy as np
import pandas as pd
from sklearn.base import BaseEstimator, TransformerMixin
from sklearn.impute import SimpleImputer
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from sklearn.utils.validation import check_is_fitted

if __package__:
    from .config import ALL_ML_FEATURES, IMPUTER_STRATEGY
else:
    from config import ALL_ML_FEATURES, IMPUTER_STRATEGY  # type: ignore[no-redef]


class CanonicalFeatureValidator(BaseEstimator, TransformerMixin):
    """Enforce canonical feature ordering, numeric conversion, and non-empty columns.

    Validates DataFrame inputs against the expected feature schema without fitting
    any dataset-level distributional statistics. Fails explicitly during `fit` if any
    training feature is entirely missing (all NaN or +/-inf) so downstream
    imputers cannot silently drop columns and alter model dimensionality.
    """

    def __init__(
        self,
        feature_names: tuple[str, ...] = ALL_ML_FEATURES,
        require_observed_training_features: bool = True,
    ) -> None:
        self.feature_names = feature_names
        self.require_observed_training_features = require_observed_training_features

    def _prepare_array(self, X: Any) -> np.ndarray:
        expected = tuple(self.feature_names)
        if not expected:
            raise ValueError("feature_names must contain at least one feature.")

        if isinstance(X, pd.DataFrame):
            missing = [col for col in expected if col not in X.columns]
            if missing:
                raise ValueError(
                    f"Missing required ML feature(s) in preprocessing input: {', '.join(missing)}"
                )
            ordered = X.loc[:, list(expected)]
            numeric_cols = []
            for col in expected:
                try:
                    series = pd.to_numeric(ordered[col], errors="raise")
                except (TypeError, ValueError) as exc:
                    raise ValueError(
                        f"Feature '{col}' contains non-numeric values and cannot be preprocessed."
                    ) from exc
                numeric_cols.append(series.to_numpy(dtype=float))
            arr = np.column_stack(numeric_cols) if len(ordered) > 0 else np.empty((0, len(expected)), dtype=float)
        else:
            arr = np.asarray(X, dtype=float)
            if arr.ndim != 2:
                raise ValueError(f"Expected 2D input array for preprocessing, got shape {arr.shape}.")
            if arr.shape[1] != len(expected):
                raise ValueError(
                    f"Expected {len(expected)} features in canonical order, got {arr.shape[1]}."
                )

        if arr.shape[0] == 0:
            raise ValueError("Cannot preprocess an empty dataset (0 rows).")

        return np.where(np.isinf(arr), np.nan, arr)

    def fit(self, X: Any, y: Any = None) -> CanonicalFeatureValidator:
        arr = self._prepare_array(X)
        if self.require_observed_training_features:
            all_missing_mask = np.isnan(arr).all(axis=0)
            if all_missing_mask.any():
                empty_cols = [
                    col for col, is_empty in zip(self.feature_names, all_missing_mask) if is_empty
                ]
                raise ValueError(
                    "Cannot fit preprocessing: training feature(s) are entirely missing (all NaN/inf): "
                    + ", ".join(empty_cols)
                )

        self.n_features_in_ = arr.shape[1]
        if isinstance(X, pd.DataFrame):
            self.feature_names_in_ = np.asarray(self.feature_names, dtype=object)
        return self

    def transform(self, X: Any) -> np.ndarray:
        check_is_fitted(self, "n_features_in_")
        return self._prepare_array(X)


def build_preprocessing_steps(
    scale_features: bool = False,
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> list[tuple[str, BaseEstimator]]:
    """Build unfitted scikit-learn preprocessing steps for FedWell models."""
    steps: list[tuple[str, BaseEstimator]] = [
        ("feature_validator", CanonicalFeatureValidator(feature_names=feature_names)),
        ("imputer", SimpleImputer(strategy=IMPUTER_STRATEGY)),
    ]
    if scale_features:
        steps.append(("scaler", StandardScaler()))
    return steps


def build_preprocessor(
    scale_features: bool = False,
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> Pipeline:
    """Create a fresh unfitted preprocessing Pipeline (median imputation + optional scaling)."""
    return Pipeline(
        steps=build_preprocessing_steps(
            scale_features=scale_features,
            feature_names=feature_names,
        )
    )
