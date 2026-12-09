-- Run once on an initialized database. Re-running preserves existing catalog rows.
BEGIN;

INSERT INTO achievements (code, name, description, xp_reward, icon_key, unlocked_color, is_active)
SELECT seed.code, seed.name, seed.description, seed.xp_reward, seed.icon_key, seed.unlocked_color, TRUE
FROM (VALUES
    ('ACCOUNT_OPENED', 'Account Opened', 'Create your first simulation.', 20, 'achievement_account_opened', '#87CFA5'),
    ('LONG_VIEW', 'Long View', 'View a nonempty one-year asset price chart.', 20, 'achievement_long_view', '#7BBBE2'),
    ('FIRST_STEPS', 'First Steps', 'Complete your first BUY.', 50, 'achievement_first_steps', '#87CFA5'),
    ('FIRST_SALE', 'First Sale', 'Complete your first SELL.', 50, 'achievement_first_sale', '#7BBBE2'),
    ('ACTIVE_TRADER', 'Active Trader', 'Complete 10 BUY or SELL trades across your simulations.', 100, 'achievement_active_trader', '#7BBBE2'),
    ('MARKET_VETERAN', 'Market Veteran', 'Complete 50 BUY or SELL trades across your simulations.', 250, 'achievement_market_veteran', '#E8C76A'),
    ('DIVERSIFIED', 'Diversified', 'Hold at least three distinct assets at the same time.', 100, 'achievement_diversified', '#B39DFF'),
    ('PORTFOLIO_BUILDER', 'Portfolio Builder', 'Hold at least five distinct assets at the same time.', 200, 'achievement_portfolio_builder', '#B39DFF'),
    ('INTO_THE_GREEN', 'Into the Green', 'Reach a total portfolio return of at least 5%.', 100, 'achievement_into_the_green', '#87CFA5'),
    ('BULL_RIDER', 'Bull Rider', 'Reach a total portfolio return of at least 10%.', 200, 'achievement_bull_rider', '#87CFA5'),
    ('MARKET_MASTER', 'Market Master', 'Reach a total portfolio return of at least 25%.', 500, 'achievement_market_master', '#E8C76A'),
    ('REALITY_CHECK', 'Reality Check', 'Reach a total portfolio return of -10% or lower.', 50, 'achievement_reality_check', '#F29C97'),
    ('PATIENT_INVESTOR', 'Patient Investor', 'Keep one simulation active for at least seven elapsed days.', 100, 'achievement_patient_investor', '#B39DFF'),
    ('LONG_TERM_INVESTOR', 'Long-Term Investor', 'Keep one simulation active for at least thirty elapsed days.', 300, 'achievement_long_term_investor', '#E8C76A')
) AS seed(code, name, description, xp_reward, icon_key, unlocked_color)
WHERE NOT EXISTS (SELECT 1 FROM achievements a WHERE a.code = seed.code)
ON CONFLICT (code) DO NOTHING;

COMMIT;
