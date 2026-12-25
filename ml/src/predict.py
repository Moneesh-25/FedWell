"""Reusable experimental inference engine and CLI for FedWell model artifacts.

SECURITY WARNING:
This module deserializes model artifacts using `joblib.load`, which relies on
Python's `pickle` protocol. Loading an untrusted `.joblib` file can execute
arbitrary code. Only load artifacts generated locally by trusted FedWell runs.

PROTOTYPE NOTICE:
All predictions returned here are experimental and non-clinical. They do not
represent psychological diagnoses, clinical risk categories, or intervention
recommendations, and are kept strictly local (never uploaded externally).
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
import json
from pathlib import Path
import sys
from typing import Any

import joblib
import numpy as np
import pandas as pd

if __package__:
    from .config import (
        ALL_ML_FEATURES,
        ARTIFACT_SCHEMA_VERSION,
        FEATURE_ENGINEERING_VERSION,
        MAX_QUESTIONNAIRE_SCORE,
        MIN_QUESTIONNAIRE_SCORE,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        TARGET_COLUMNS,
    )
    from .feature_engineering import build_feature_matrix
else:
    from config import (  # type: ignore[no-redef]
        ALL_ML_FEATURES,
        ARTIFACT_SCHEMA_VERSION,
        FEATURE_ENGINEERING_VERSION,
        MAX_QUESTIONNAIRE_SCORE,
        MIN_QUESTIONNAIRE_SCORE,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        TARGET_COLUMNS,
    )
    from feature_engineering import build_feature_matrix  # type: ignore[no-redef]

EXPERIMENTAL_DISCLAIMER: str = (
    "EXPERIMENTAL PROTOTYPE ONLY (non-clinical): Unvalidated research output "
    "from small-sample baseline models. Do not use for clinical assessment or "
    "intervention decisions."
)

_REQUIRED_ARTIFACT_KEYS: tuple[str, ...] = (
    "model",
    "model_name",
    "feature_names",
    "target_names",
    "artifact_schema_version",
    "feature_engineering_version",
    "prototype_only",
)


@dataclass(frozen=True)
class PredictionResult:
    """Structured inference output preserving raw scores and range flags."""

    model_name: str
    predictions: pd.DataFrame
    out_of_range_flags: pd.DataFrame
    any_out_of_range: bool
    feature_names: tuple[str, ...]
    target_names: tuple[str, ...]
    experimental: bool = True
    clinical_use_allowed: bool = False
    disclaimer: str = EXPERIMENTAL_DISCLAIMER

    def to_records(self) -> list[dict[str, Any]]:
        """Serialize predictions and explicit out-of-range flags cleanly."""
        records: list[dict[str, Any]] = []
        for idx in self.predictions.index:
            pred_row = {
                target: float(self.predictions.loc[idx, target]) for target in self.target_names
            }
            flag_row = {
                target: bool(self.out_of_range_flags.loc[idx, f"{target}_out_of_range"])
                for target in self.target_names
            }
            records.append(
                {
                    "row_index": int(idx) if isinstance(idx, (int, np.integer)) else str(idx),
                    "model_name": self.model_name,
                    "experimental": self.experimental,
                    "clinical_use_allowed": self.clinical_use_allowed,
                    "predictions": pred_row,
                    "out_of_range_flags": flag_row,
                    "any_out_of_range": bool(self.out_of_range_flags.loc[idx, "any_out_of_range"]),
                }
            )
        return records


def validate_artifact(artifact: Any) -> Mapping[str, Any]:
    """Validate structure, versions, and feature/target schema of a loaded artifact."""
    if not isinstance(artifact, Mapping):
        raise ValueError("Invalid model artifact: expected a dictionary payload.")

    missing = [key for key in _REQUIRED_ARTIFACT_KEYS if key not in artifact]
    if missing:
        raise ValueError(
            f"Invalid model artifact: missing required metadata key(s): {', '.join(missing)}"
        )

    if artifact["artifact_schema_version"] != ARTIFACT_SCHEMA_VERSION:
        raise ValueError(
            f"Incompatible artifact_schema_version '{artifact['artifact_schema_version']}'; "
            f"expected '{ARTIFACT_SCHEMA_VERSION}'."
        )
    if artifact["feature_engineering_version"] != FEATURE_ENGINEERING_VERSION:
        raise ValueError(
            f"Incompatible feature_engineering_version '{artifact['feature_engineering_version']}'; "
            f"expected '{FEATURE_ENGINEERING_VERSION}'."
        )
    if tuple(artifact["feature_names"]) != ALL_ML_FEATURES:
        raise ValueError(
            "Artifact feature_names do not match canonical ALL_ML_FEATURES ordering."
        )
    if tuple(artifact["target_names"]) != TARGET_COLUMNS:
        raise ValueError(
            "Artifact target_names do not match canonical TARGET_COLUMNS ordering."
        )
    if artifact.get("prototype_only") is not True:
        raise ValueError("Artifact metadata must explicitly set prototype_only=True.")

    model = artifact["model"]
    if not hasattr(model, "predict") or not callable(model.predict):
        raise ValueError("Invalid model artifact: 'model' object does not implement .predict().")

    return artifact


def load_trusted_artifact(artifact_path: Path) -> Mapping[str, Any]:
    """Load and validate a trusted local joblib artifact.

    Security note: `joblib.load` unpickles binary data and must only be invoked on
    trusted local model artifacts, never files from untrusted sources.
    """
    src_path = Path(__file__).resolve().parent
    for import_root in (str(src_path), str(src_path.parent)):
        if import_root not in sys.path:
            sys.path.insert(0, import_root)

    path = Path(artifact_path)
    if not path.exists():
        raise FileNotFoundError(f"Model artifact not found: {path}")
    if path.suffix.lower() != ".joblib":
        raise ValueError(f"Expected a .joblib model artifact, got: {path}")

    loaded = joblib.load(path)
    return validate_artifact(loaded)


def _coerce_input_dataframe(
    records: pd.DataFrame | Mapping[str, Any] | Sequence[Mapping[str, Any]],
) -> pd.DataFrame:
    if isinstance(records, pd.DataFrame):
        df = records.copy()
    elif isinstance(records, Mapping):
        df = pd.DataFrame([dict(records)])
    elif isinstance(records, Sequence) and not isinstance(records, (str, bytes)):
        if len(records) == 0:
            raise ValueError("Inference input sequence is empty (0 records).")
        df = pd.DataFrame([dict(item) for item in records])
    else:
        raise TypeError(
            "Inference input must be a pandas DataFrame, single record mapping, "
            "or sequence of record mappings."
        )

    if df.empty:
        raise ValueError("Inference input contains 0 records.")

    missing = [col for col in ORIGINAL_BEHAVIOURAL_FEATURES if col not in df.columns]
    if missing:
        raise ValueError(
            f"Missing required behavioural feature(s) for inference: {', '.join(missing)}"
        )

    return df


def predict_from_artifact(
    artifact: Mapping[str, Any],
    records: pd.DataFrame | Mapping[str, Any] | Sequence[Mapping[str, Any]],
) -> PredictionResult:
    """Run raw experimental inference using a validated FedWell model artifact."""
    validated = validate_artifact(artifact)
    df = _coerce_input_dataframe(records)

    feature_names = tuple(validated["feature_names"])
    target_names = tuple(validated["target_names"])

    X = build_feature_matrix(df)[list(feature_names)]
    raw_preds = np.asarray(validated["model"].predict(X), dtype=float)

    expected_shape = (len(X), len(target_names))
    if raw_preds.shape != expected_shape:
        raise ValueError(
            f"Unexpected prediction shape {raw_preds.shape}; expected {expected_shape}."
        )
    if not np.isfinite(raw_preds).all():
        raise ValueError("Model inference produced non-finite (NaN or +/-inf) predictions.")

    predictions_df = pd.DataFrame(raw_preds, index=df.index.copy(), columns=list(target_names))

    # Preserve raw predictions while explicitly flagging scores outside [1, 5]
    flag_data: dict[str, pd.Series] = {}
    any_row_flags = pd.Series(False, index=predictions_df.index)
    for target in target_names:
        out_mask = (predictions_df[target] < MIN_QUESTIONNAIRE_SCORE) | (
            predictions_df[target] > MAX_QUESTIONNAIRE_SCORE
        )
        flag_data[f"{target}_out_of_range"] = out_mask
        any_row_flags = any_row_flags | out_mask
    flag_data["any_out_of_range"] = any_row_flags
    flags_df = pd.DataFrame(flag_data, index=predictions_df.index.copy())

    return PredictionResult(
        model_name=str(validated["model_name"]),
        predictions=predictions_df,
        out_of_range_flags=flags_df,
        any_out_of_range=bool(any_row_flags.any()),
        feature_names=feature_names,
        target_names=target_names,
    )


def predict_from_file(
    artifact_path: Path,
    records: pd.DataFrame | Mapping[str, Any] | Sequence[Mapping[str, Any]],
) -> PredictionResult:
    """Convenience wrapper to load a trusted local artifact and run inference."""
    artifact = load_trusted_artifact(artifact_path)
    return predict_from_artifact(artifact, records)


def _load_inference_input_file(input_path: Path) -> pd.DataFrame:
    path = Path(input_path)
    if not path.exists():
        raise FileNotFoundError(f"Inference input file not found: {path}")

    suffix = path.suffix.lower()
    if suffix == ".csv":
        return pd.read_csv(path)
    if suffix == ".json":
        with path.open("r", encoding="utf-8") as handle:
            payload = json.load(handle)
        if isinstance(payload, Mapping) and "records" in payload:
            payload = payload["records"]
        if isinstance(payload, Mapping):
            return pd.DataFrame([dict(payload)])
        if isinstance(payload, list):
            return pd.DataFrame(payload)
        raise ValueError("JSON input must be a record object, list of records, or {'records': [...]}.")
    raise ValueError(f"Unsupported inference input format '{suffix}'. Expected .csv or .json.")


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Run local experimental non-clinical inference from a trusted FedWell .joblib "
            "model artifact. Security note: load only locally generated trusted artifacts."
        )
    )
    parser.add_argument(
        "--model",
        type=Path,
        required=True,
        help="Path to a trusted local .joblib model artifact.",
    )
    parser.add_argument(
        "--input",
        type=Path,
        required=True,
        help="Path to input .csv or .json file containing the 11 behavioural features.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help="Optional local .json path to write structured experimental prediction output.",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)

    try:
        input_df = _load_inference_input_file(args.input)
        result = predict_from_file(args.model, input_df)
    except (FileNotFoundError, ValueError, TypeError, json.JSONDecodeError) as exc:
        print(f"Inference failed: {exc}", file=sys.stderr)
        return 1

    output_payload = {
        "status": "experimental_prototype_only",
        "clinical_use_allowed": result.clinical_use_allowed,
        "disclaimer": result.disclaimer,
        "model_name": result.model_name,
        "record_count": len(result.predictions),
        "any_out_of_range": result.any_out_of_range,
        "results": result.to_records(),
    }

    if args.output is not None:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("w", encoding="utf-8") as handle:
            json.dump(output_payload, handle, indent=2)
        print(f"Experimental predictions written to: {args.output}")

    print(result.disclaimer)
    print(f"Model: {result.model_name} | Records: {len(result.predictions)}")
    combined = pd.concat([result.predictions.round(4), result.out_of_range_flags], axis=1)
    print(combined.to_string())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
