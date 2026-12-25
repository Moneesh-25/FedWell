# FedWell Machine Learning Research Workspace

This directory contains the reproducible Python workspace for dataset validation, exploratory data analysis (EDA), modular feature engineering, centralized baseline training, and local experimental inference for exported **FedWell** daily behavioural and psychological check-in records.

> **Research Stage Notice:** The centralized baseline pipeline has been functionally verified on **4 test records from 3 participants**. This 4-record sample is suitable **only for functional testing and pipeline verification**, not for scientific performance conclusions, statistical correlation claims, or generalization. Predictions are **experimental and non-clinical**. Personalized learning, uncertainty estimation, behavioural drift detection, and federated learning are **not** implemented yet and remain planned research stages.

---

## 1. Modular Architecture & Directory Structure

```text
ml/
├── data/
│   ├── raw/                  # Local raw exports (ignored by Git; .gitkeep tracked)
│   └── processed/            # Local cleaned/derived exports (ignored by Git; .gitkeep tracked)
├── models/                   # Serialized .joblib models (ignored by Git; .gitkeep tracked)
├── notebooks/
│   ├── 01_exploratory_data_analysis.ipynb
│   └── 02_baseline_models.ipynb
├── results/                  # Local evaluation outputs (ignored by Git; .gitkeep tracked)
├── src/
│   ├── config.py             # Centralized features, targets, bounds, versions, and hyperparameters
│   ├── validate_dataset.py   # Schema, bounds, duplicate, and session-consistency validator
│   ├── feature_engineering.py# Leakage-free row-wise engineering of 7 features (18 total inputs)
│   ├── preprocessing.py      # Unfitted sklearn preprocessing (canonical validation, median imputer, scaler)
│   ├── model_factory.py      # Fresh Dummy, Ridge, and Random Forest multi-output baselines
│   ├── evaluate.py           # Participant-aware LeaveOneGroupOut CV with per-fold cloning
│   ├── train.py              # End-to-end training pipeline and CLI
│   └── predict.py            # Local experimental inference engine and CLI
├── tests/
│   ├── test_validate_dataset.py
│   ├── test_feature_engineering.py
│   ├── test_preprocessing.py
│   ├── test_model_factory.py
│   ├── test_evaluate.py
│   ├── test_train.py
│   └── test_predict.py
├── requirements.txt
└── README.md
```

---

## 2. Environment Setup & Execution

The workspace supports both **Ubuntu WSL 2** (primary ML environment, Python `3.14.4`, `scikit-learn 1.10.0` in `~/.venvs/fedwell`) and **Windows** (`ml/.venv`).

### Option A: Ubuntu WSL 2 (Primary ML Environment)

From Ubuntu WSL 2:

```bash
cd "/mnt/c/Users/<username>/AndroidStudioProjects/DigitalWellbeing/ml"
source ~/.venvs/fedwell/bin/activate
```

To recreate the environment on Linux/WSL if needed:

```bash
python3 -m venv ~/.venvs/fedwell
source ~/.venvs/fedwell/bin/activate
python -m pip install --upgrade pip
pip install -r requirements.txt
```

### Option B: Windows PowerShell

```powershell
cd ml
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
pip install -r requirements.txt
```

Core libraries (`requirements.txt`): `pandas`, `numpy`, `matplotlib`, `seaborn`, `scikit-learn` (with `joblib`), `jupyterlab`, `ipykernel`, and `pytest`. Deep learning and federated learning frameworks (PyTorch, TensorFlow, Flower) are intentionally excluded at this stage.

---

## 3. Dataset Validation & Automated Tests

From `ml/` with your virtual environment activated:

```bash
python src/validate_dataset.py --input data/raw/daily_records.csv
pytest -v tests
```

- **Standard tests without private data:** All core unit tests in `ml/tests/` use synthetic DataFrames and temporary directories (`tmp_path`), so the suite passes without any exported participant CSV. Optional local-dataset equivalence checks in `test_feature_engineering.py`, `test_evaluate.py`, and `test_train.py` call `pytest.skip(...)` automatically if `data/raw/daily_records.csv` is not present.
- **`src/validate_dataset.py`** verifies all 16 required `public.ml_dataset` columns, missing values, `(participant_code, local_date)` uniqueness, nonnegative behavioural metrics, `[0, 1440]` / `[0, 420]` bounds, `[1, 5]` questionnaire scores, `YYYY-MM-DD` dates, and diagnostic session-consistency warnings.

---

## 4. Training Pipeline & CLI (`src/train.py`)

`src/train.py` validates an input CSV, computes the canonical 18 behavioural features (`11` original + `7` engineered), runs participant-grouped `LeaveOneGroupOut` cross-validation (fitting preprocessing strictly inside each training fold), writes `baseline_detailed_results.csv` and `baseline_summary.csv` to `<output-dir>/results/`, refits fresh baseline estimators on the full validated dataset, and serializes `.joblib` artifacts to `<output-dir>/models/`.

### Training Commands

```bash
# Evaluate and train all 3 baseline models into a chosen output directory
python src/train.py --input data/raw/daily_records.csv --output-dir .

# Train selected models only into an isolated verification directory
python src/train.py --input data/raw/daily_records.csv --output-dir results/verification_run --models ridge_regression random_forest

# Explicitly allow replacing existing .joblib artifacts
python src/train.py --input data/raw/daily_records.csv --output-dir . --overwrite
```

### Training CLI Arguments

| Argument | Description | Default / Required |
|---|---|---|
| `--input` | Path to exported training `.csv` dataset | `data/raw/daily_records.csv` |
| `--output-dir` | Output root where `models/` and `results/` are written | Required |
| `--models` | One or more of `dummy_regressor`, `ridge_regression`, `random_forest`, or `all` | `all` |
| `--overwrite` | Allow overwriting existing `.joblib` model artifacts | `False` (raises error if target `.joblib` exists) |

### Serialized Artifact Metadata Format

Each `<model_key>.joblib` file stores a Python dictionary with:

- `model`: fitted fresh scikit-learn estimator or `Pipeline`
- `model_key`: canonical model key (`dummy_regressor`, `ridge_regression`, or `random_forest`)
- `model_name`: human-readable baseline name
- `feature_names`: ordered list of 18 canonical input feature names (`ALL_ML_FEATURES`)
- `target_names`: ordered list of 3 target variable names (`habitual_checking_score`, `perceived_overuse_score`, `state_fomo_score`)
- `training_record_count`: integer number of training records
- `training_participant_count`: integer number of distinct participants
- `training_timestamp_utc`: ISO-8601 UTC timestamp
- `artifact_schema_version`: schema version string (`1.0.0`)
- `feature_engineering_version`: feature engineering version string (`1.0.0`)
- `dependency_versions`: `python`, `numpy`, `pandas`, `scikit_learn`, and `joblib` versions
- `random_seed`: random seed (`42`)
- `prototype_only`: boolean `True`

Participant identifiers, raw records, target rows, and out-of-fold predictions are **never** stored in model metadata.

---

## 5. Local Inference Engine & CLI (`src/predict.py`)

`src/predict.py` loads a trusted local `.joblib` artifact, verifies metadata schema/version and canonical feature/target ordering, computes the 7 engineered features from raw behavioural inputs (without requiring questionnaire scores or participant identifiers), and outputs unclipped experimental predictions with explicit `[1, 5]` out-of-range flags.

### Inference Commands

```bash
# Single JSON record or batch CSV/JSON printed to console
python src/predict.py --model models/ridge_regression.joblib --input path/to/sample.json

# Write structured experimental prediction JSON locally
python src/predict.py --model models/random_forest.joblib --input path/to/batch.csv --output results/local_preds.json
```

### Inference CLI Arguments

| Argument | Description | Default / Required |
|---|---|---|
| `--model` | Path to a trusted local `.joblib` model artifact | Required |
| `--input` | Path to `.csv` or `.json` containing the 11 original behavioural features | Required |
| `--output` | Optional local `.json` path to write structured predictions and flags | `None` (stdout only) |

Predictions are explicitly marked `experimental=True` and `clinical_use_allowed=False`. Values outside `[1, 5]` are preserved unclipped for baseline fidelity and flagged via per-target `*_out_of_range` and `any_out_of_range` booleans. No clinical risk labels, intervention recommendations, or network/Supabase uploads are performed.

---

## 6. Privacy & Security Considerations

- **Untrusted `joblib` / `pickle` risk:** `joblib.load` deserializes binary `pickle` streams and can execute arbitrary code if fed a malicious or tampered file. Load `.joblib` artifacts **only** from trusted local FedWell runs.
- **No participant data in Git:** Exported datasets (`ml/data/raw/*`), processed exports (`ml/data/processed/*`), trained binaries (`ml/models/*`, `*.joblib`), generated outputs (`ml/results/*`), `*.csv`, `*predictions*`, and credentials are excluded by the root `.gitignore`.
- **Sanitized metadata & notebooks:** Model metadata retains aggregate counts only, and tracked notebooks store cleared outputs so participant records and local paths are not committed.

---

## 7. Integrated Research Notebooks & Preliminary Verification Results

Both research notebooks import the shared modules under `ml/src/` so validation, feature engineering, preprocessing, model construction, `LeaveOneGroupOut` evaluation, and artifact inspection stay consistent with the Python codebase.

Launch interactive JupyterLab or execute non-destructively in Ubuntu WSL 2:

```bash
# Interactive session
python -m jupyterlab

# Headless verification into an external temporary directory (keeps repo outputs clean)
jupyter nbconvert --to notebook --execute --output-dir=/tmp/fedwell_nb_exec notebooks/01_exploratory_data_analysis.ipynb notebooks/02_baseline_models.ipynb
```

1. **`notebooks/01_exploratory_data_analysis.ipynb`**: Inspects dataset health via `validate_dataframe`, summarizes usage by pseudonymized aliases (`P-01`, `P-02`, ...), inspects the 7 engineered features (`feature_engineering.py`) and canonical matrix `build_feature_matrix`, and demonstrates `build_preprocessor(scale_features=True)`.
2. **`notebooks/02_baseline_models.ipynb`**: Runs `validate_dataframe`, inspects `LeaveOneGroupOut` participant separation, evaluates `DummyRegressor`, `Ridge`, and `RandomForestRegressor` (`model_factory.py` + `evaluate.py`), plots MAE/RMSE comparisons, and runs `train_and_save` / `load_trusted_artifact` / `predict_from_artifact` inside a temporary directory by default (`EXPORT_PERSISTENT_ARTIFACTS = False`) so existing `ml/models/` and `ml/results/` files are not overwritten.

### Preliminary Pipeline-Verification Results (4 Test Records, 3 Participants)

> **Caution:** These `LeaveOneGroupOut` metrics verify software execution on 4 test records only and carry **no** statistical or scientific validity. Personalized learning, uncertainty estimation, behavioural drift detection, and federated learning remain unimplemented future research stages.

| Model | Mean MAE | Mean RMSE |
|---|---|---|
| Dummy Regressor | `0.7222` | `0.8901` |
| Random Forest | `0.7733` | `0.8859` |
| Ridge Regression | `1.1975` | `1.6562` |
