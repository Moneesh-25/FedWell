# FedWell

**Personalized Digital Wellbeing and Behavioural Drift Research**

FedWell is a research-oriented project investigating personalized machine learning for detecting changes in smartphone behavioural patterns, with a focus on data quality, prediction uncertainty, and digital wellbeing.

The project builds on the **FedWell** Android application (package `com.moneesh.digitalwellbeing`), which provides the foundation for collecting daily questionnaire responses and exploring smartphone usage patterns.

> **Status:** Active prototype development. Android data collection, behavioural feature extraction, session analytics, and FedWell application branding are implemented; formal validation, extended backend workflows, and research ML components remain in progress.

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

- FedWell application branding, launcher icon, splash screen, updated colour palette, and Home/Insights navigation.
- Event-based daily screen-time extraction and application name resolution using Android `UsageStatsManager` (`UsageEvents`), filtering system overlays and duplicate events.
- Behavioural feature extraction covering phone unlocks, app openings, app switches, and unique applications used.
- Session analytics covering total usage sessions, average and longest session duration, short session count, average session gap, and night-time usage duration displayed on the Insights screen.
- Nine-item daily questionnaire (Habitual Checking, Perceived Overuse, and State FoMO) with local storage and Supabase daily record upload support.

Screen-time, behavioural, and session metrics are implemented for prototype exploration and require formal accuracy validation before use in research experiments.

## 3. Technology Stack

| Component | Technology | Status |
|---|---|---|
| Android application | Kotlin, Jetpack Compose | Implemented prototype |
| Behavioural & session analytics | Android UsageStatsManager (`UsageEvents`) | Implemented; validation pending |
| Backend | Supabase Edge Functions, PostgreSQL | Initial upload integration |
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
