"""Dataset validation utility for FedWell daily behavioural and questionnaire exports."""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field
import json
from pathlib import Path
import sys
from typing import Iterable

import pandas as pd

if __package__:
    from .config import (
        DATE_COLUMN,
        MAX_DAILY_SCREEN_MINUTES,
        MAX_NIGHT_USAGE_MINUTES,
        MAX_QUESTIONNAIRE_SCORE,
        MIN_QUESTIONNAIRE_SCORE,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        PARTICIPANT_GROUP_COLUMN,
        REQUIRED_DATASET_COLUMNS,
        TARGET_COLUMNS,
    )
else:
    from config import (  # type: ignore[no-redef]
        DATE_COLUMN,
        MAX_DAILY_SCREEN_MINUTES,
        MAX_NIGHT_USAGE_MINUTES,
        MAX_QUESTIONNAIRE_SCORE,
        MIN_QUESTIONNAIRE_SCORE,
        ORIGINAL_BEHAVIOURAL_FEATURES,
        PARTICIPANT_GROUP_COLUMN,
        REQUIRED_DATASET_COLUMNS,
        TARGET_COLUMNS,
    )

REQUIRED_COLUMNS: tuple[str, ...] = REQUIRED_DATASET_COLUMNS
NONNEGATIVE_BEHAVIOURAL_COLUMNS: tuple[str, ...] = ORIGINAL_BEHAVIOURAL_FEATURES
QUESTIONNAIRE_COLUMNS: tuple[str, ...] = TARGET_COLUMNS


@dataclass
class ValidationReport:
    """Structured outcome of FedWell dataset validation checks."""

    row_count: int
    column_count: int
    missing_columns: list[str] = field(default_factory=list)
    missing_values: dict[str, int] = field(default_factory=dict)
    errors: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)

    @property
    def is_valid(self) -> bool:
        return len(self.errors) == 0

    def format_summary(self) -> str:
        lines = [
            f"Dataset rows: {self.row_count}, columns: {self.column_count}",
            f"Validation passed: {self.is_valid}",
        ]
        if self.missing_columns:
            lines.append(f"Missing required columns ({len(self.missing_columns)}): {', '.join(self.missing_columns)}")
        if self.missing_values:
            missing_desc = ", ".join(f"{col}={cnt}" for col, cnt in self.missing_values.items())
            lines.append(f"Missing values detected: {missing_desc}")
        if self.errors:
            lines.append(f"Errors ({len(self.errors)}):")
            lines.extend(f"  - {err}" for err in self.errors)
        if self.warnings:
            lines.append(f"Diagnostic warnings ({len(self.warnings)}):")
            lines.extend(f"  - {warn}" for warn in self.warnings)
        return "\n".join(lines)


def load_dataset(path: Path) -> pd.DataFrame:
    """Load an exported FedWell dataset from CSV or JSON using relative or resolved paths."""
    if not path.exists():
        raise FileNotFoundError(f"Dataset file not found: {path}")

    suffix = path.suffix.lower()
    if suffix == ".csv":
        return pd.read_csv(path)
    if suffix == ".json":
        with path.open("r", encoding="utf-8") as handle:
            raw = json.load(handle)
        if isinstance(raw, dict) and "records" in raw:
            raw = raw["records"]
        if not isinstance(raw, list):
            raise ValueError("JSON dataset must be a list of records or an object with a 'records' list.")
        return pd.DataFrame(raw)
    raise ValueError(f"Unsupported dataset format '{suffix}'. Expected .csv or .json.")


def _to_numeric(series: pd.Series) -> pd.Series:
    return pd.to_numeric(series, errors="coerce")


def validate_dataframe(
    df: pd.DataFrame,
    required_columns: Iterable[str] = REQUIRED_COLUMNS,
) -> ValidationReport:
    """Validate schema, integrity, bounds, and session consistency of a FedWell dataframe."""
    required = tuple(required_columns)
    report = ValidationReport(row_count=len(df), column_count=len(df.columns))

    missing_cols = [col for col in required if col not in df.columns]
    report.missing_columns = missing_cols
    if missing_cols:
        report.errors.append(
            f"Missing required column(s): {', '.join(missing_cols)}"
        )

    if df.empty:
        report.warnings.append("Dataset contains 0 rows.")
        return report

    # 1. Missing values check across present required columns
    present_required = [col for col in required if col in df.columns]
    for col in present_required:
        series = df[col]
        blank_mask = series.isna()
        if series.dtype == object or pd.api.types.is_string_dtype(series):
            blank_mask = blank_mask | (series.astype(str).str.strip() == "")
        null_count = int(blank_mask.sum())
        if null_count > 0:
            report.missing_values[col] = null_count
            report.errors.append(f"Column '{col}' has {null_count} missing value(s).")

    # 2. Valid dates check
    parsed_dates: pd.Series | None = None
    if DATE_COLUMN in df.columns:
        raw_dates = df[DATE_COLUMN]
        non_missing_dates = raw_dates.notna() & (raw_dates.astype(str).str.strip() != "")
        parsed_dates = pd.to_datetime(raw_dates, format="%Y-%m-%d", errors="coerce")
        invalid_date_count = int((non_missing_dates & parsed_dates.isna()).sum())
        if invalid_date_count > 0:
            report.errors.append(
                f"Column '{DATE_COLUMN}' has {invalid_date_count} invalid date(s); expected YYYY-MM-DD."
            )

    # 3. Duplicate participant-date records
    if PARTICIPANT_GROUP_COLUMN in df.columns and DATE_COLUMN in df.columns:
        if parsed_dates is not None:
            valid_key_mask = (
                df[PARTICIPANT_GROUP_COLUMN].notna()
                & (df[PARTICIPANT_GROUP_COLUMN].astype(str).str.strip() != "")
                & parsed_dates.notna()
            )
            key_frame = pd.DataFrame(
                {
                    PARTICIPANT_GROUP_COLUMN: df.loc[valid_key_mask, PARTICIPANT_GROUP_COLUMN]
                    .astype(str)
                    .str.strip(),
                    DATE_COLUMN: parsed_dates.loc[valid_key_mask].dt.strftime("%Y-%m-%d"),
                }
            )
            dup_count = int(key_frame.duplicated(keep="first").sum())
            if dup_count > 0:
                report.errors.append(
                    f"Found {dup_count} duplicate ({PARTICIPANT_GROUP_COLUMN}, {DATE_COLUMN}) record(s)."
                )

    # 4. Nonnegative behavioural features and schema bounds
    numeric_cols: dict[str, pd.Series] = {}
    for col in NONNEGATIVE_BEHAVIOURAL_COLUMNS:
        if col not in df.columns:
            continue
        series = df[col]
        non_missing = series.notna() & (series.astype(str).str.strip() != "")
        numeric = _to_numeric(series)
        numeric_cols[col] = numeric

        non_numeric_count = int((non_missing & numeric.isna()).sum())
        if non_numeric_count > 0:
            report.errors.append(
                f"Behavioural feature '{col}' has {non_numeric_count} non-numeric value(s)."
            )

        negative_count = int((numeric < 0).sum())
        if negative_count > 0:
            report.errors.append(
                f"Behavioural feature '{col}' has {negative_count} negative value(s)."
            )

    if "total_screen_minutes" in numeric_cols:
        over_day = int((numeric_cols["total_screen_minutes"] > MAX_DAILY_SCREEN_MINUTES).sum())
        if over_day > 0:
            report.errors.append(
                f"Column 'total_screen_minutes' has {over_day} value(s) exceeding {MAX_DAILY_SCREEN_MINUTES} minutes."
            )

    if "night_usage_minutes" in numeric_cols:
        over_night = int((numeric_cols["night_usage_minutes"] > MAX_NIGHT_USAGE_MINUTES).sum())
        if over_night > 0:
            report.errors.append(
                f"Column 'night_usage_minutes' has {over_night} value(s) exceeding {MAX_NIGHT_USAGE_MINUTES} minutes (23:00-06:00 window)."
            )

    # 5. Questionnaire scores between 1 and 5
    for col in QUESTIONNAIRE_COLUMNS:
        if col not in df.columns:
            continue
        series = df[col]
        non_missing = series.notna() & (series.astype(str).str.strip() != "")
        numeric = _to_numeric(series)

        non_numeric_count = int((non_missing & numeric.isna()).sum())
        if non_numeric_count > 0:
            report.errors.append(
                f"Questionnaire score '{col}' has {non_numeric_count} non-numeric value(s)."
            )

        out_of_range = int(
            ((numeric < MIN_QUESTIONNAIRE_SCORE) | (numeric > MAX_QUESTIONNAIRE_SCORE)).sum()
        )
        if out_of_range > 0:
            report.errors.append(
                f"Questionnaire score '{col}' has {out_of_range} value(s) outside [{MIN_QUESTIONNAIRE_SCORE}, {MAX_QUESTIONNAIRE_SCORE}]."
            )

    # 6. Session duration consistency checks (diagnostic warnings only)
    _add_session_consistency_warnings(numeric_cols, report)

    return report


def _add_session_consistency_warnings(
    numeric_cols: dict[str, pd.Series],
    report: ValidationReport,
) -> None:
    session_count = numeric_cols.get("session_count")
    avg_sec = numeric_cols.get("average_session_seconds")
    longest_sec = numeric_cols.get("longest_session_seconds")
    short_count = numeric_cols.get("short_session_count")
    avg_gap_sec = numeric_cols.get("average_session_gap_seconds")
    total_screen_min = numeric_cols.get("total_screen_minutes")
    night_min = numeric_cols.get("night_usage_minutes")

    if session_count is not None and avg_sec is not None and longest_sec is not None:
        valid = session_count.notna() & avg_sec.notna() & longest_sec.notna()
        inconsistent = int(
            (valid & (session_count > 0) & (longest_sec + 1e-6 < avg_sec)).sum()
        )
        if inconsistent > 0:
            report.warnings.append(
                f"Session consistency warning: {inconsistent} row(s) have longest_session_seconds < average_session_seconds."
            )

        zero_session_nonzero_dur = int(
            (valid & (session_count == 0) & ((avg_sec > 0) | (longest_sec > 0))).sum()
        )
        if zero_session_nonzero_dur > 0:
            report.warnings.append(
                f"Session consistency warning: {zero_session_nonzero_dur} row(s) have session_count == 0 with positive session duration."
            )

    if session_count is not None and short_count is not None:
        valid = session_count.notna() & short_count.notna()
        excess_short = int((valid & (short_count > session_count)).sum())
        if excess_short > 0:
            report.warnings.append(
                f"Session consistency warning: {excess_short} row(s) have short_session_count > session_count."
            )

    if session_count is not None and avg_gap_sec is not None:
        valid = session_count.notna() & avg_gap_sec.notna()
        gap_with_single = int((valid & (session_count <= 1) & (avg_gap_sec > 0)).sum())
        if gap_with_single > 0:
            report.warnings.append(
                f"Session consistency warning: {gap_with_single} row(s) report positive average_session_gap_seconds with <= 1 session."
            )

    if session_count is not None and avg_sec is not None and total_screen_min is not None:
        valid = session_count.notna() & avg_sec.notna() & total_screen_min.notna()
        estimated_session_min = (session_count * avg_sec) / 60.0
        large_divergence = int(
            (valid & ((estimated_session_min - total_screen_min).abs() > 60.0)).sum()
        )
        if large_divergence > 0:
            report.warnings.append(
                f"Session consistency warning: {large_divergence} row(s) show > 60 min divergence between session duration sum and total_screen_minutes (expected when launcher/overlay exclusions differ)."
            )

    if night_min is not None and total_screen_min is not None:
        valid = night_min.notna() & total_screen_min.notna()
        excess_night = int((valid & (night_min > total_screen_min)).sum())
        if excess_night > 0:
            report.warnings.append(
                f"Session consistency warning: {excess_night} row(s) have night_usage_minutes > total_screen_minutes."
            )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate an exported FedWell daily_records dataset (CSV or JSON)."
    )
    parser.add_argument(
        "--input",
        type=Path,
        default=Path("data/raw/daily_records.csv"),
        help="Relative path to exported dataset file (default: data/raw/daily_records.csv).",
    )
    args = parser.parse_args(argv)

    try:
        df = load_dataset(args.input)
    except (FileNotFoundError, ValueError) as exc:
        print(f"Cannot load dataset: {exc}", file=sys.stderr)
        return 2

    report = validate_dataframe(df)
    print(report.format_summary())
    return 0 if report.is_valid else 1


if __name__ == "__main__":
    raise SystemExit(main())
