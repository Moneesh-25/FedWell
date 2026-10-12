# FedWell

**Personalized Digital Wellbeing and Behavioural Drift Research**

FedWell is a research-oriented project investigating personalized machine learning for detecting changes in smartphone behavioural patterns, with a focus on data quality, prediction uncertainty, and digital wellbeing.

The project builds on **DigitalWellbeing**, an Android application that provides the foundation for collecting daily questionnaire responses and exploring smartphone usage patterns.

> **Status:** Early development. Android application foundation implemented; backend integration and research components in progress.

---

## 1. Research Overview

Digital behaviour can vary across individuals and change over time. FedWell aims to investigate whether personalized models can identify meaningful behavioural changes while accounting for incomplete data and uncertainty in model predictions.

### Research objectives

- Investigate personalized behavioural drift detection.
- Evaluate the effect of missing and low-quality data.
- Explore uncertainty-aware predictions and cautious abstention.
- Compare population-level and personalized models.
- Investigate federated learning as a privacy-conscious training approach.

These are proposed research directions and will be evaluated experimentally.

## 2. Android Application

The current application is built with Kotlin and Jetpack Compose.

### Implemented foundation

- Digital wellbeing dashboard and navigation.
- Screen-time retrieval through Android usage statistics.
- Daily questionnaire with locally stored responses.
- Basic wellbeing-related interface.

Screen-time measurements require further validation before use in research experiments.

## 3. Technology Stack

| Component | Technology | Status |
|---|---|---|
| Android application | Kotlin, Jetpack Compose | Implemented foundation |
| Usage statistics | Android UsageStatsManager | Initial implementation |
| Backend | Supabase Edge Functions, PostgreSQL | Integration in progress |
| Machine learning | Python, scikit-learn | Planned |
| Federated learning | To be evaluated | Planned |
| Version control | Git, GitHub | In use |

## 4. Development Roadmap

- [x] Establish the Android application foundation.
- [x] Create the GitHub repository and initial project documentation.
- [ ] Complete and validate backend uploads.
- [ ] Implement reliable upload retries and data export.
- [ ] Establish participant consent, privacy safeguards, and research ethics.
- [ ] Conduct a pilot study and assess data quality.
- [ ] Establish baseline machine learning models.
- [ ] Evaluate personalization and uncertainty estimation.
- [ ] Investigate federated learning experiments.

## 5. Privacy and Ethics

Digital wellbeing data may be sensitive. Any participant study must follow informed consent, data minimization, secure storage, and applicable institutional ethics requirements.

Participant records, device tokens, API secrets, and service-role keys must not be committed to the repository.

## 6. Limitations

FedWell is a research project, not a clinical diagnostic system. Its outputs must not be interpreted as medical diagnoses. Research claims will depend on empirical evaluation and appropriate validation.

## License

No open-source license has been selected yet.
