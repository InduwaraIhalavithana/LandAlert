-- Short texts under a warning. Who wrote one is never shown, only a number that means nothing outside this warning. A text goes with the
-- warning or with the account of its writer.
CREATE TABLE report_comment (
  id            NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT report_comment_pk PRIMARY KEY,
  report_id     NUMBER(19) NOT NULL CONSTRAINT report_comment_report_fk REFERENCES report (id) ON DELETE CASCADE,
  user_id       NUMBER(19) NOT NULL CONSTRAINT report_comment_user_fk REFERENCES app_user (id) ON DELETE CASCADE, -- unlike a vote: the text can be personal
  member_no     NUMBER(9), -- "Member 2": the same for all comments of one person on this warning. Empty for who posted the warning
  text          VARCHAR2(300 CHAR) NOT NULL,
  posted_at     TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  flagged_at    TIMESTAMP WITH TIME ZONE, -- the first time somebody reported it
  admin_told_at TIMESTAMP WITH TIME ZONE  -- when a mail to the admin counted it, once
);
-- How many numbers were given on this warning. It only goes up, so nobody gets the number of a person whose comments are gone.
ALTER TABLE report ADD (members NUMBER(9) DEFAULT 0 NOT NULL);

CREATE INDEX report_comment_report_ix ON report_comment (report_id, id);
CREATE INDEX report_comment_user_ix ON report_comment (user_id);
-- For the admin's list and the mail. CommentRepository uses the very same words, otherwise Oracle reads the whole table.
CREATE INDEX report_comment_flagged_ix ON report_comment (CASE WHEN flagged_at IS NOT NULL THEN id END);

CREATE TABLE comment_flag (
  comment_id NUMBER(19) NOT NULL CONSTRAINT comment_flag_comment_fk REFERENCES report_comment (id) ON DELETE CASCADE,
  user_id    NUMBER(19) NOT NULL CONSTRAINT comment_flag_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  flagged_at TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT comment_flag_pk PRIMARY KEY (comment_id, user_id)
);
CREATE INDEX comment_flag_user_ix ON comment_flag (user_id);

-- The API can only read these. Every change goes through report_rules.
GRANT SELECT ON report_comment TO warnings_app;
GRANT SELECT ON comment_flag TO warnings_app;

ALTER TABLE admin_log DROP CONSTRAINT admin_log_action_ck;
ALTER TABLE admin_log ADD CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT')
  OR action IN ('HIDDEN', 'BLOCKED', 'UNBLOCKED', 'COMMENT_DELETED', 'HIDDEN_FAKE', 'HIDDEN_MISTAKE', 'FAKE_CORRECTED', 'PUSH_APPROVED') AND about IS NOT NULL);
