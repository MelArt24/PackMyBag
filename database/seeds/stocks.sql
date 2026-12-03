BEGIN;

INSERT INTO assets (
    type_code,
    ticker,
    name,
    market_code,
    quote_currency,
    unit,
    quantity_step,
    is_active
)
VALUES
    ('STOCK', 'AAPL', 'Apple Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'MSFT', 'Microsoft Corporation', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'NVDA', 'NVIDIA Corporation', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'GOOGL', 'Alphabet Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'AMZN', 'Amazon.com Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'META', 'Meta Platforms Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'TSLA', 'Tesla Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'AMD', 'Advanced Micro Devices Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'INTC', 'Intel Corporation', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'NFLX', 'Netflix Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'AVGO', 'Broadcom Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'JPM', 'JPMorgan Chase & Co.', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'V', 'Visa Inc.', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'KO', 'The Coca-Cola Company', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'MCD', 'McDonald''s Corporation', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'DIS', 'The Walt Disney Company', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'WMT', 'Walmart Inc.', 'NASDAQ', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'XOM', 'Exxon Mobil Corporation', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'JNJ', 'Johnson & Johnson', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE),
    ('STOCK', 'NKE', 'Nike Inc.', 'NYSE', 'USD', 'SHARE', 0.000001, TRUE)
ON CONFLICT ON CONSTRAINT uq_assets_market_instrument
DO NOTHING;

COMMIT;
