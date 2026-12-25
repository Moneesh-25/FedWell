"""Reusable training pipeline and CLI for FedWell baseline models.

Workflow:
1. Load and validate an exported dataset via `validate_dataset`.
2. Engineer canonical 18 behavioural features via `feature_engineering`.
3. Run participant-grouped LeaveOneGroupOut evaluation via `evaluate`.
4. Refit fresh baseline instances on the full validated dataset.
5. Persist aggregate MAE/RMSE metrics and sanitized joblib model artifacts.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
import sys
from typing import Any, Sequence

import joblib
import numpy as np
import pandas as pd
import sklearn
from sklearn.base import clone

if __package__:
    from .config import (
        ALL_ML_FEATURES,
        ARTIFACT_SCHEMA_VERSION,
        BASELINE_MODEL_SPECS,
        FEATURE_ENGINEERING_VERSION,
        PARTICIPANT_GROUP_COLUMN,
        RANDOM_SEED,
        TARGET_COLUMNS,
    )
    from .evaluate import EvaluationResult, evaluate_models
    from .feature_engineering import build_feature_matrix
    from .model_factory import create_baseline_model
    from .validate_dataset import load_dataset, validate_dataframe
else:
    from config import (  # type: ignore[no-redef]
        ALL_ML_FEATURES,
        ARTIFACT_SCHEMA_VERSION,
        BASELINE_MODEL_SPECS,
        FEATURE_ENGINEERING_VERSION,
        PARTICIPANT_GROUP_COLUMN,
        RANDOM_SEED,
        TARGET_COLUMNS,
    )
    from evaluate import EvaluationResult, evaluate_models  # type: ignore[no-redef]
    from feature_engineering import build_feature_matrix  # type: ignore[no-redef]
    from model_factory import create_baseline_model  # type: ignore[no-redef]
    from validate_dataset import load_dataset, validate_dataframe  # type: ignore[no-redef]

SUPPORTED_MODEL_KEYS: tuple[str, ...] = tuple(spec.key for spec in BASELINE_MODEL_SPECS)


@dataclass(frozen=True)
class TrainingRunResult:
    """Structured output returned after a completed FedWell training run."""

    detailed_metrics: pd.DataFrame
    summary_metrics: pd.DataFrame
    evaluation_results: dict[str, EvaluationResult]
    artifact_paths: dict[str, Path]
    detailed_metrics_path: Path
    summary_metrics_path: Path
    training_record_count: int
    training_participant_count: int


def _resolve_model_specs(selected_models: Sequence[str] | None) -> list[tuple[str, str]]:
    spec_by_key = {spec.key: spec.display_name for spec in BASELINE_MODEL_SPECS}
    if not selected_models or "all" in selected_models:
        return [(spec.key, spec.display_name) for spec in BASELINE_MODEL_SPECS]

    resolved: list[tuple[str, str]] = []
    seen: set[str] = set()
    for key in selected_models:
        if key not in spec_by_key:
            supported = ", ".join((*SUPPORTED_MODEL_KEYS, "all"))
            raise ValueError(f"Unsupported model selection '{key}'. Choose from: {supported}.")
        if key not in seen:
            resolved.append((key, spec_by_key[key]))
            seen.add(key)
    return resolved


def _dependency_versions() -> dict[str, str]:
    return {
        "python": sys.version.split()[0],
        "numpy": np.__version__,
        "pandas": pd.__version__,
        "scikit_learn": sklearn.__version__,
        "joblib": joblib.__version__,
    }


def _build_artifact_payload(
    fitted_model: Any,
    model_key: str,
    model_name: str,
    record_count: int,
    participant_count: int,
    trained_at_utc: str,
) -> dict[str, Any]:
    """Assemble sanitized model artifact metadata without participant or raw data."""
    return {
        "model": fitted_model,
        "model_key": model_key,
        "model_name": model_name,
        "feature_names": list(ALL_ML_FEATURES),
        "target_names": list(TARGET_COLUMNS),
        "training_record_count": int(record_count),
        "training_participant_count": int(participant_count),
        "training_timestamp_utc": trained_at_utc,
        "artifact_schema_version": ARTIFACT_SCHEMA_VERSION,
        "feature_engineering_version": FEATURE_ENGINEERING_VERSION,
        "dependency_versions": _dependency_versions(),
        "random_seed": RANDOM_SEED,
        "prototype_only": True,
    }


def train_and_save(
    input_path: Path,
    output_dir: Path,
    selected_models: Sequence[str] | None = None,
    overwrite: bool = False,
) -> TrainingRunResult:
    """Validate dataset, run LeaveOneGroupOut evaluation, refit models, and save outputs."""
    input_path = Path(input_path)
    output_dir = Path(output_dir)
    if input_path.suffix.lower() != ".csv":
        raise ValueError(f"Training input must be a .csv file, got: {input_path}")

    chosen_specs = _resolve_model_specs(selected_models)
    models_dir = output_dir / "models"
    results_dir = output_dir / "results"

    planned_artifact_paths = {key: models_dir / f"{key}.joblib" for key, _ in chosen_specs}
    if not overwrite:
        existing = [str(path) for path in planned_artifact_paths.values() if path.exists()]
        if existing:
            raise FileExistsError(
                "Model artifact(s) already exist and overwrite=False (--overwrite not set): "
                + ", ".join(existing)
            )

    df = load_dataset(input_path)
    report = validate_dataframe(df)
    if not report.is_valid:
        raise ValueError(f"Dataset validation failed:\n{report.format_summary()}")

    X = build_feature_matrix(df)
    y = df[list(TARGET_COLUMNS)].astype(float).copy()
    groups = df[PARTICIPANT_GROUP_COLUMN].astype(str).str.strip().copy()

    cv_models = [(display_name, create_baseline_model(key)) for key, display_name in chosen_specs]
    detailed_df, summary_df, eval_results = evaluate_models(cv_models, X, y, groups)

    models_dir.mkdir(parents=True, exist_ok=True)
    results_dir.mkdir(parents=True, exist_ok=True)

    detailed_path = results_dir / "baseline_detailed_results.csv"
    summary_path = results_dir / "baseline_summary.csv"
    detailed_df.to_csv(detailed_path, index=False)
    summary_df.to_csv(summary_path)

    trained_at_utc = datetime.now(timezone.utc).isoformat()
    record_count = int(len(X))
    participant_count = int(groups.nunique())

    saved_paths: dict[str, Path] = {}
    for model_key, display_name in chosen_specs:
        fresh_model = clone(create_baseline_model(model_key))
        fresh_model.fit(X, y)

        artifact = _build_artifact_payload(
            fitted_model=fresh_model,
            model_key=model_key,
            model_name=display_name,
            record_count=record_count,
            participant_count=participant_count,
            trained_at_utc=trained_at_utc,
        )
        target_path = planned_artifact_paths[model_key]
        joblib.dump(artifact, target_path)
        saved_paths[model_key] = target_path

    return TrainingRunResult(
        detailed_metrics=detailed_df,
        summary_metrics=summary_df,
        evaluation_results=eval_results,
        artifact_paths=saved_paths,
        detailed_metrics_path=detailed_path,
        summary_metrics_path=summary_path,
        training_record_count=record_count,
        training_participant_count=participant_count,
    )


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Train and evaluate FedWell centralized baseline models using participant-aware "
            "LeaveOneGroupOut cross-validation."
        )
    )
    parser.add_argument(
        "--input",
        type=Path,
        default=Path("data/raw/daily_records.csv"),
        help="Path to validated training CSV dataset (default: data/raw/daily_records.csv).",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        required=True,
        help="Output directory where models/ and results/ subdirectories are written.",
    )
    parser.add_argument(
        "--models",
        nargs="+",
        default=["all"],
        choices=[*SUPPORTED_MODEL_KEYS, "all"],
        help="Model key(s) to evaluate and fit, or 'all' (default: all).",
    )
    parser.add_argument(
        "--overwrite",
        action="store_true",
        help="Allow overwriting existing serialized model artifacts in <output-dir>/models/.",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)

    try:
        result = train_and_save(
            input_path=args.input,
            output_dir=args.output_dir,
            selected_models=args.models,
            overwrite=args.overwrite,
        )
    except (FileNotFoundError, FileExistsError, ValueError, TypeError) as exc:
        print(f"Training failed: {exc}", file=sys.stderr)
        return 1

    print(
        f"Training completed: records={result.training_record_count}, "
        f"participants={result.training_participant_count}"
    )
    print("\nSummary LeaveOneGroupOut metrics:")
    print(result.summary_metrics.round(4).to_string())
    print("\nSaved artifacts:")
    for model_key, path in result.artifact_paths.items():
        print(f"  - {model_key}: {path}")
    print(f"Detailed metrics saved to: {result.detailed_metrics_path}")
    print(f"Summary metrics saved to: {result.summary_metrics_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
