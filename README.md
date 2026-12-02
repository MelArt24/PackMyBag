# PackMyBag

PackMyBag is an Android application for simulating investments in financial assets using virtual money. It allows users to practice portfolio management, explore market behavior, and track investment performance without risking real funds.

> **Project status:** Early development. The Android
> application is connected to the Ktor backend for registration, sign-in,
> session refresh, and logout. PostgreSQL is hosted on Neon.

## Planned Features

- **Virtual trading** - buy and sell stocks and cryptocurrencies using simulated funds.
- **Fractional investments** - purchase fractions of supported assets.
- **Portfolio tracking** - monitor holdings, available balance, and investment performance.
- **Historical charts** - explore asset performance across different time periods.
- **Achievements and progression** - earn experience, increase levels, and unlock achievements.
- **Simulation reset** - start a new simulation while preserving previous simulation history and progression.
- **Account-linked portfolios** - maintain individual portfolios and investment history.

## Tech Stack

| Component | Technology |
|---|---|
| Android | Kotlin, Jetpack Compose, Material 3 |
| Navigation | Navigation Compose |
| Serialization | Kotlinx Serialization |
| Backend | Kotlin, Ktor, Netty |
| Database | PostgreSQL (Neon) |
| Hosting | Google Cloud (planned) |
| Version Control | Git, GitHub |

## Repository Structure

```text
PackMyBag/
├── android/       # Android application
├── backend/       # Backend service
├── database/      # PostgreSQL schema and migrations
├── docs/          # Project documentation
└── README.md      # Project overview
```

## Documentation

- [Project Overview](docs/overview.md)
- [System Architecture](docs/architecture.md)
- [Database Design](docs/database.md)
- [API Reference](docs/api.md)
- [Android Authentication Setup](docs/android-auth.md)
- [PostgreSQL Schema](database/packmybag_schema.sql)

## Disclaimer

PackMyBag is an educational investment simulator. It does not execute real trades, manage real funds, or provide personalized financial advice.
