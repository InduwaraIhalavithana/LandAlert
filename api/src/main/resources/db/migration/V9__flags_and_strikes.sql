-- Flags on a report, hiding it, and strikes for posting fake ones. The rules are in the package report_rules.
-- Who flagged a report goes with their account. That it was flagged stays, on the report itself.
CREATE TABLE report_flag (
  report_id  NUMBER(19) NOT NULL CONSTRAINT report_flag_report_fk REFERENCES report (id) ON DELETE CASCADE,
  user_id    NUMBER(19) NOT NULL CONSTRAINT report_flag_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  flagged_at TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT report_flag_pk PRIMARY KEY (report_id, user_id)
);
CREATE INDEX report_flag_user_ix ON report_flag (user_id);

ALTER TABLE report ADD (
  flagged_at    TIMESTAMP WITH TIME ZONE, -- the first flag
  admin_told_at TIMESTAMP WITH TIME ZONE, -- when a mail to the admin counted it, once
  hidden_at     TIMESTAMP WITH TIME ZONE, -- by the admin; it ends at that moment
  hidden_reason VARCHAR2(10 CHAR),
  CONSTRAINT report_hidden_ck CHECK (hidden_at IS NULL AND hidden_reason IS NULL
    OR hidden_at IS NOT NULL AND hidden_reason IS NOT NULL AND hidden_reason IN ('FAKE', 'MISTAKE'))
);

-- One for each report hidden as fake. It outlives the report, so it holds what the person is told about it.
CREATE TABLE strike (
  id        NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT strike_pk PRIMARY KEY,
  user_id   NUMBER(19) NOT NULL CONSTRAINT strike_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  report_id NUMBER(19) CONSTRAINT strike_report_fk REFERENCES report (id) ON DELETE SET NULL CONSTRAINT strike_report_uq UNIQUE,
  type_code VARCHAR2(10 CHAR) NOT NULL CONSTRAINT strike_type_fk REFERENCES report_type (code),
  posted_at TIMESTAMP WITH TIME ZONE NOT NULL,
  given_at  TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL
);
CREATE INDEX strike_user_ix ON strike (user_id);

GRANT SELECT ON report_flag TO warnings_app;
GRANT SELECT ON strike TO warnings_app;

ALTER TABLE admin_log DROP CONSTRAINT admin_log_action_ck;
ALTER TABLE admin_log ADD (
  about NUMBER(19), -- the number of the report, or of the account for UNBLOCKED; no link, because the log stays when they go
  CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT')
    OR action IN ('HIDDEN_FAKE', 'HIDDEN_MISTAKE', 'UNBLOCKED') AND about IS NOT NULL)
);
GRANT INSERT (about) ON admin_log TO warnings_app;
