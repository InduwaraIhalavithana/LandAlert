-- A warning hidden as fake by mistake can be changed to a mistake (report_rules.correct). That gets a line of its own in the log.
ALTER TABLE admin_log DROP CONSTRAINT admin_log_action_ck;
ALTER TABLE admin_log ADD CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT')
  OR action IN ('HIDDEN_FAKE', 'HIDDEN_MISTAKE', 'FAKE_CORRECTED', 'UNBLOCKED') AND about IS NOT NULL);
