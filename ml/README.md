# FedWell Machine Learning Research Workspace

This directory contains the reproducible Python workspace for dataset validation, exploratory data analysis (EDA), feature engineering, and centralized baseline model verification for exported **FedWell** daily behavioural and psychological check-in records.

> **Research Stage Notice:** The centralized baseline pipeline has been functionally verified on **4 test records from 3 participants**. This 4-record sample is suitable **only for functional testing and pipeline verification**, not for scientific performance conclusions, statistical correlation claims, or generalization. Personalized learning, uncertainty estimation, behavioural drift detection, and federated learning are **not** implemented yet and remain planned research stages.

---

## 1. Directory Structure

```text
ml/
├── data/
│   ├── raw/          # Local raw exports (ignored by Git; .gitkeep tracked)
│   └── processed/    # Local cleaned/derived exports (ignored by Git; .gitkeep tracked)
├── models/           # Serialized .joblib models (ignored by Git; .gitkeep tracked)
├── notebooks/
│   ├── 01_exploratory_data_analysis.ipynb
│   └── 02_baseline_models.ipynb
├── results/          # Local evaluation outputs (ignored by Git; .gitkeep tracked)
├── src/
│   └── validate_dataset.py
├── tests/
│   └── test_validate_dataset.py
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

## 3. Placing Exported Datasets (Privacy Rule)

Export sanitized `public.ml_dataset` view data manually into `ml/data/raw/` (for example, `ml/data/raw/daily_records.csv`).

- Never commit participant datasets, device tokens, invitation codes, or credentials.
- `ml/data/raw/*`, `ml/data/processed/*`, `ml/models/*`, `ml/results/*` (except `.gitkeep`), `*.csv`, `*.joblib`, and `*predictions*` are excluded by the root `.gitignore`.
- Tracked notebooks are stored with cleared outputs so participant metrics and local paths are not committed.

---

## 4. Dataset Validation & Unit Tests

From `ml/` with your virtual environment activated:

```bash
python src/validate_dataset.py --input data/raw/daily_records.csv
pytest -v tests
```

`src/validate_dataset.py` checks:
- All 16 required `public.ml_dataset` columns (`participant_code`, `local_date`, `total_screen_minutes`, 3 questionnaire scores, and 10 behavioural/session features).
- Missing values across required columns.
- Duplicate `(participant_code, local_date)` records.
- Nonnegative behavioural features and schema bounds (`total_screen_minutes` in `[0, 1440]`, `night_usage_minutes` in `[0, 420]`).
- Questionnaire scores (`habitual_checking_score`, `perceived_overuse_score`, `state_fomo_score`) within `[1, 5]`.
- Valid `YYYY-MM-DD` calendar dates.
- Session duration consistency checks emitted as diagnostic warnings.

---

## 5. Research Notebooks & Baseline Pipeline

Launch JupyterLab from `ml/`:

```bash
python -m jupyterlab
```

1. **`notebooks/01_exploratory_data_analysis.ipynb`**:
   - Loads `../data/raw/daily_records.csv`, runs `validate_dataframe`, inspects descriptive statistics and distributions, summarizes usage by pseudonymized participant aliases (`P-01`, `P-02`, ...), engineers 7 derived behavioural features (total 18 candidate features: 11 original + 7 engineered), and demonstrates a `SimpleImputer(strategy="median")` + `StandardScaler()` preprocessing pipeline (demonstration only, not for evaluation).
2. **`notebooks/02_baseline_models.ipynb`**:
   - Loads `../data/raw/daily_records.csv` using `load_dataset` and runs `validate_dataframe` (`assert report.is_valid`) before feature engineering, then maps `participant_code` to pseudonymized aliases (`P-01`..`P-03`) and drops raw `participant_code`.
   - Uses 11 original behavioural features + 7 engineered features (`unlock_intensity`, `app_switch_intensity`, `app_open_intensity`, `short_session_ratio`, `session_intensity`, `night_usage_ratio`, `session_gap_minutes`) to predict 3 psychological target variables (`habitual_checking_score`, `perceived_overuse_score`, `state_fomo_score`).
   - Evaluates `DummyRegressor(strategy="mean")`, `Pipeline([SimpleImputer, StandardScaler, Ridge(alpha=1.0)])`, and `Pipeline([SimpleImputer, RandomForestRegressor(..., random_state=42)])` using `LeaveOneGroupOut` participant-aware cross-validation (preprocessing fitted strictly inside each CV fold to prevent leakage) with `MAE` and `RMSE`.
   - Saves aggregate metrics (`baseline_detailed_results.csv`, `baseline_summary.csv`, `baseline_comparison.png`) to `results/` and serialized `Pipeline` artifacts (`*.joblib`) to `models/` (verified via load + prediction shape/finiteness assertions).

### Preliminary Pipeline-Verification Results (4 Test Records, 3 Participants)

> **Caution:** These numbers verify software execution on 4 test records only and carry **no** statistical or scientific validity.

| Model | Mean MAE | Mean RMSE |
|---|---|---|
| Dummy Regressor | `0.7222` | `0.8901` |
| Random Forest | `0.7733` | `0.8859` |
| Ridge Regression | `1.1975` | `1.6562` |
