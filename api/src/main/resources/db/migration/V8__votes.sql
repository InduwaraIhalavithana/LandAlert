-- Votes on a report. One per person, which can be changed. The rules are in the package report_rules.
CREATE TABLE report_vote (
  id        NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT report_vote_pk PRIMARY KEY,
  report_id NUMBER(19) NOT NULL CONSTRAINT report_vote_report_fk REFERENCES report (id) ON DELETE CASCADE,
  user_id   NUMBER(19) CONSTRAINT report_vote_user_fk REFERENCES app_user (id) ON DELETE SET NULL, -- empty once the account is gone; the vote stays
  vote      VARCHAR2(8 CHAR) NOT NULL,
  counts    NUMBER(1) NOT NULL, -- 0 when the account was new at the first vote on this report; it stays 0
  extended  NUMBER(1) DEFAULT 0 NOT NULL, -- 1 once this person has moved the end time; nobody does so twice
  CONSTRAINT report_vote_ck CHECK (vote IN ('SEEN', 'NOT_TRUE', 'CLEARED') AND counts IN (0, 1) AND extended IN (0, 1))
);
-- Not a plain UNIQUE (report_id, user_id): Oracle would then allow only one vote without a person on each report.
CREATE UNIQUE INDEX report_vote_one_ix ON report_vote (CASE WHEN user_id IS NOT NULL THEN report_id END, user_id);
CREATE INDEX report_vote_report_ix ON report_vote (report_id);
CREATE INDEX report_vote_user_ix ON report_vote (user_id);

ALTER TABLE report ADD (
  disputed_at TIMESTAMP WITH TIME ZONE, -- empty again when the confirmations catch up
  cleared_at  TIMESTAMP WITH TIME ZONE  -- final
);

GRANT SELECT ON report_vote TO warnings_app;
