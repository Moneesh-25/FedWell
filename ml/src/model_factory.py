"""Model factory functions for FedWell centralized multi-output baselines."""

from __future__ import annotations

from collections.abc import Callable

from sklearn.base import BaseEstimator
from sklearn.dummy import DummyRegressor
from sklearn.ensemble import RandomForestRegressor
from sklearn.linear_model import Ridge
from sklearn.pipeline import Pipeline

if __package__:
    from .config import (
        ALL_ML_FEATURES,
        BASELINE_MODEL_SPECS,
        DUMMY_REGRESSOR_PARAMS,
        RANDOM_FOREST_PARAMS,
        RIDGE_REGRESSION_PARAMS,
    )
    from .preprocessing import build_preprocessing_steps
else:
    from config import (  # type: ignore[no-redef]
        ALL_ML_FEATURES,
        BASELINE_MODEL_SPECS,
        DUMMY_REGRESSOR_PARAMS,
        RANDOM_FOREST_PARAMS,
        RIDGE_REGRESSION_PARAMS,
    )
    from preprocessing import build_preprocessing_steps  # type: ignore[no-redef]


def create_dummy_regressor(
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> DummyRegressor:
    """Return a fresh multi-output DummyRegressor matching the baseline notebook."""
    del feature_names  # DummyRegressor predicts target means without reading X features.
    return DummyRegressor(**dict(DUMMY_REGRESSOR_PARAMS))


def create_ridge_pipeline(
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> Pipeline:
    """Return a fresh Ridge Regression pipeline with median imputation and scaling."""
    steps = build_preprocessing_steps(scale_features=True, feature_names=feature_names)
    steps.append(("regressor", Ridge(**dict(RIDGE_REGRESSION_PARAMS))))
    return Pipeline(steps=steps)


def create_random_forest_pipeline(
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> Pipeline:
    """Return a fresh Random Forest pipeline with median imputation and no scaling."""
    steps = build_preprocessing_steps(scale_features=False, feature_names=feature_names)
    steps.append(("regressor", RandomForestRegressor(**dict(RANDOM_FOREST_PARAMS))))
    return Pipeline(steps=steps)


_MODEL_BUILDERS: dict[str, Callable[[tuple[str, ...]], BaseEstimator]] = {
    "dummy_regressor": create_dummy_regressor,
    "ridge_regression": create_ridge_pipeline,
    "random_forest": create_random_forest_pipeline,
}


def create_baseline_model(
    model_key: str,
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> BaseEstimator:
    """Instantiate a fresh baseline model by config key (e.g. 'ridge_regression')."""
    builder = _MODEL_BUILDERS.get(model_key)
    if builder is None:
        supported = ", ".join(sorted(_MODEL_BUILDERS))
        raise ValueError(f"Unsupported model key '{model_key}'. Expected one of: {supported}.")
    return builder(feature_names)


def create_all_baseline_models(
    feature_names: tuple[str, ...] = ALL_ML_FEATURES,
) -> dict[str, BaseEstimator]:
    """Return fresh baseline models keyed by their display names in config order."""
    return {
        spec.display_name: create_baseline_model(spec.key, feature_names=feature_names)
        for spec in BASELINE_MODEL_SPECS
    }
