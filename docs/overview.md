# PackMyBag - Project Overview & Requirements

## 1. Project Overview

PackMyBag is an Android application that simulates investing in financial markets using virtual USD funds.

Users can build investment portfolios, buy and sell assets at market-based prices, track performance, and earn achievements without risking real money.

The application is intended for educational and simulation purposes only.

## 2. User Accounts

- Users register and log in using an email address and password.
- Each user may have at most one active investment simulation at a time.
- Users can create their first investment simulation after registration.
- Users may have multiple independent authentication sessions.
- Account progression, including experience points (XP), levels, and achievements, persists across simulation resets.
- Previous simulations remain available as read-only history.

## 3. Investment Simulation

### 3.1 Initial Balance

When starting a simulation, users select their initial virtual balance in USD.

Available presets:

- $100
- $500
- $1,000
- $5,000
- $10,000
- $20,000

Users may also enter a custom amount between **$100 and $20,000**, inclusive.

### 3.2 Supported Assets

**Initial release:**
- Stocks
- Cryptocurrencies

**Potential future expansion:**
- ETFs
- Currencies
- Precious metals

All supported asset types allow fractional purchases.

### 3.3 Trading

Users can buy and sell supported assets using virtual funds.

Confirmed rules:

- Purchases cannot exceed the available virtual cash balance.
- Sales cannot exceed the quantity currently held.
- Transactions use market-based asset prices.
- Both buys and sells of supported US-listed stocks and ETFs require a fresh
  quote and an open regular trading session. Sessions run Monday through Friday
  from 09:30 inclusive to 16:00 exclusive in America/New_York, subject to
  exchange holidays and scheduled early closures.
- Extended-hours and overnight stock and ETF trades are outside the simulation.
  Market-data collection and display continue outside regular trading hours.
  These trading-hour restrictions apply to US-listed stocks and ETFs.
- Missing or stale price data must not be used to execute transactions.
- Duplicate transaction requests must not create duplicate trades.
- Trading operations must maintain consistent balances and holdings.
- Trading commissions are initially zero, with support for introducing fees later.

**Stock purchase limits:**

A user's cumulative purchases of a stock within a trading session cannot exceed 1% of its Average Daily Trading Volume (ADTV), calculated over the previous 20 completed trading sessions.

Repeated purchases within the same session count toward this limit.

The corresponding liquidity rules for cryptocurrencies require further specification.

## 4. Portfolio Management

The application provides:

- Total portfolio value in USD.
- Available virtual cash.
- Profit or loss relative to the initial balance.
- Current holdings and their values.
- Transaction history.
- Historical portfolio performance.

Portfolio history is stored using **daily end-of-day snapshots**.

Intraday portfolio-value snapshots are not required.

Asset price charts are planned for the following periods:

- 1 day
- 1 week
- 1 month
- 1 year

Portfolio-level historical charts must use the available daily snapshots rather than imply intraday portfolio history.

## 5. Achievements & Progression

Users earn achievements and experience points through investment-related activities.

The progression system includes:

- Experience points (XP).
- User levels.
- Unlockable achievements.
- Persistent achievement history.

Potential achievements include completing the first investment, reaching a profit milestone, experiencing a significant loss, and maintaining a simulation for a defined period.

Exact achievement conditions and XP rewards will be specified separately.

## 6. Simulation Lifecycle

Users can reset their active simulation from the application settings.

Reset behavior:

1. The current simulation is ended and archived.
2. Its transaction history and historical portfolio data are preserved.
3. A new simulation is created with a newly selected initial balance.
4. Previous simulations remain accessible in read-only mode.
5. User XP, levels, and achievements remain unchanged.

Reset does not delete the user's account, historical simulations, or authentication sessions.

## 7. Market Data

Tiingo is the selected stock market-data provider. The cryptocurrency data provider remains to be selected.

The application uses external market data to provide asset prices and historical charts.

General requirements:

- Market data must be obtained from an appropriate external provider.
- Price freshness must be checked before executing transactions.
- The application must handle unavailable or outdated prices.
- Stock market schedules govern simulated trade execution.
- Data refresh intervals depend on provider capabilities and operational limits.

## 8. System Components

PackMyBag is planned as a client-server application consisting of:

- **Android application:** user interface and client-side interactions.
- **Backend service:** authentication, trading rules, simulation management, and market-data integration.
- **PostgreSQL database:** persistent storage of users, simulations, holdings, transactions, portfolio history, and progression.
- **External market-data provider:** asset quotes and historical prices.

The backend is planned for deployment on Google Cloud.

Detailed implementation decisions belong in `architecture.md` and `database.md`.

## 9. Open Decisions

The following topics require further specification:

- Cryptocurrency market-data provider.
- Market-data policies for future asset classes.
- Cryptocurrency liquidity and purchase limits.
- Exact achievement definitions and XP rewards.
- Dividend processing rules.
- Final asset catalog and search behavior.
- Detailed trading execution and pricing policies.

## 10. Scope Boundaries

PackMyBag does not execute real financial transactions or manage real funds.

The initial release focuses on virtual portfolio simulation, basic trading, historical performance, and user progression.

Additional asset classes, advanced investment features, and other extensions may be introduced in future versions.

## Related Documentation

- [System Architecture](architecture.md) - system components and interactions.
- [Database Design](database.md) - database structure and persistence rules.
- [API Reference](api.md) - HTTP endpoints and client-facing contracts.
