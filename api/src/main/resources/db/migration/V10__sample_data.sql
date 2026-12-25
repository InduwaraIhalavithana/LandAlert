-- Made-up people and warnings for tests and the demo (SampleData.java). The mark on a report is its own, because the report can outlive
-- the account. It is set by report_rules.post, so what somebody posts while signed in as a sample person is marked too.
ALTER TABLE app_user ADD (sample NUMBER(1) DEFAULT 0 NOT NULL CONSTRAINT app_user_sample_ck CHECK (sample IN (0, 1)));
ALTER TABLE report ADD (sample NUMBER(1) DEFAULT 0 NOT NULL CONSTRAINT report_sample_ck CHECK (sample IN (0, 1)));

-- The API may still make accounts, but never choose their mark, their number or their age.
REVOKE INSERT ON app_user FROM warnings_app;
GRANT INSERT (email, password_hash) ON app_user TO warnings_app;

-- For the admin's two lists and the mail: only the few reports they are about are in these. ReviewRepository uses the very same words,
-- otherwise Oracle reads the whole table.
CREATE INDEX report_open_ix ON report (CASE WHEN hidden_at IS NULL AND (flagged_at IS NOT NULL OR disputed_at IS NOT NULL) THEN id END);
CREATE INDEX report_hidden_ix ON report (CASE WHEN hidden_at IS NOT NULL THEN id END);
