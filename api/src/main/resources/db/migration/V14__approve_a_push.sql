-- The admin can send the alert before three people have confirmed the warning. On the map it stays "not confirmed yet".
ALTER TABLE report ADD approved_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE admin_log DROP CONSTRAINT admin_log_action_ck;
ALTER TABLE admin_log ADD CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT')
  OR action IN ('HIDDEN_FAKE', 'HIDDEN_MISTAKE', 'FAKE_CORRECTED', 'UNBLOCKED', 'PUSH_APPROVED') AND about IS NOT NULL);

-- For the admin's list of messages that never arrived.
CREATE INDEX delivery_failed_ix ON delivery (CASE WHEN state = 'FAILED' THEN id END);
