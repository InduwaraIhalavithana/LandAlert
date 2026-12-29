-- The admin blocks and unblocks a person by hand. Strikes are gone, every vote counts at once, and hiding a warning needs no reason any more.
-- When a person was blocked. Empty for everyone else. The API may only read it: report_rules sets it.
ALTER TABLE app_user ADD (blocked_at TIMESTAMP WITH TIME ZONE);
-- Three strikes were a block, and it stays one until the admin takes it away. Fewer are forgotten.
UPDATE app_user u SET blocked_at = (SELECT MAX(s.given_at) FROM strike s WHERE s.user_id = u.id)
WHERE (SELECT COUNT(*) FROM strike s WHERE s.user_id = u.id) >= 3;
DROP TABLE strike;

-- Votes of accounts that were less than a day old. They were never part of a warning's numbers, and those people can vote again.
DELETE FROM report_vote WHERE counts = 0;
ALTER TABLE report_vote DROP CONSTRAINT report_vote_ck;
ALTER TABLE report_vote DROP COLUMN counts;
ALTER TABLE report_vote ADD CONSTRAINT report_vote_ck CHECK (vote IN ('SEEN', 'NOT_TRUE', 'CLEARED') AND extended IN (0, 1));

ALTER TABLE report DROP CONSTRAINT report_hidden_ck;
ALTER TABLE report DROP COLUMN hidden_reason;

-- Old lines keep their words: HIDDEN_FAKE, HIDDEN_MISTAKE, FAKE_CORRECTED and PUSH_APPROVED.
ALTER TABLE admin_log DROP CONSTRAINT admin_log_action_ck;
ALTER TABLE admin_log ADD CONSTRAINT admin_log_action_ck CHECK (action IN ('ACCOUNT_MADE', 'PASSWORD_SET', 'SIGNED_IN', 'SIGNED_OUT')
  OR action IN ('HIDDEN', 'BLOCKED', 'UNBLOCKED', 'HIDDEN_FAKE', 'HIDDEN_MISTAKE', 'FAKE_CORRECTED', 'PUSH_APPROVED') AND about IS NOT NULL);
