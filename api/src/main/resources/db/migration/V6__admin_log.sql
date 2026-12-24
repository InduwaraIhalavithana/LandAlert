-- What the admin did, and when. No email address is stored here: it is looked up in app_user when the log is read.
-- No ON DELETE CASCADE on purpose: the API may delete accounts, and a cascade would let it empty the log that way.
CREATE TABLE admin_log (
  id       NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT admin_log_pk PRIMARY KEY,
  admin_id NUMBER(19)        NOT NULL CONSTRAINT admin_log_admin_fk REFERENCES app_user (id),
  action   VARCHAR2(20 CHAR) NOT NULL,
  done_at  TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT'))
);
-- Without it every account deletion reads and locks the whole log.
CREATE INDEX admin_log_admin_ix ON admin_log (admin_id);

-- The API can add a line and read the log, never change or delete one. It cannot choose the time or the number either.
GRANT SELECT, INSERT (admin_id, action) ON admin_log TO warnings_app;
