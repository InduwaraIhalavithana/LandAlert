-- The rules that must be right when two people act at the same moment. Flyway runs this file again whenever it changes.
-- It works with the rights of the owner, so the API needs none on the tables. Nothing here commits: the caller's transaction does.
-- Locks are always taken in this order: the person, then the type or the report, then the comment.
CREATE OR REPLACE PACKAGE report_rules AS
  /* Metres between two spots. Right to about 1 m within a few kilometres. */
  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC;

  /* Makes a report, marked as a sample when the person is one. When the same type is already marked close by, it makes none and p_near lists those reports,
     leaving out the ones the person already said are something else (p_different). p_blocked is 1 when the person may not post.
     No answer at all: the account is gone. */
  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2, p_blocked OUT NUMBER);

  /* Saves or changes a person's vote (SEEN, NOT_TRUE or CLEARED) and moves the report to its new state and end time.
     p_result: COUNTED, OWN (only CLEARED is possible on one's own), CLEARED (too late),
     BLOCKED (the person may not vote) or NONE (ended or never there). No answer at all: the account is gone. */
  PROCEDURE vote(p_user NUMBER, p_id NUMBER, p_vote VARCHAR2, p_result OUT VARCHAR2);

  /* Deletes a person's own report, unless someone confirmed it. A flagged or disputed one only ends, so that the admin can still judge it.
     p_result: DELETED, CONFIRMED (too late) or NONE (not theirs, ended or never there). */
  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* Tells the admin that a report is bad. Changes nothing for anyone else. p_result: FLAGGED (also the second time), OWN or NONE.
     No answer at all: the account is gone. */
  PROCEDURE flag(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* For the admin: takes a report away from everyone, also one that has ended already. p_result: HIDDEN, SAME (it was hidden before) or NONE. */
  PROCEDURE hide(p_id NUMBER, p_result OUT VARCHAR2);

  /* For the admin: this person may not post, vote or comment any more. What they did stays. p_result: BLOCKED, SAME (blocked before) or NONE (gone). */
  PROCEDURE block(p_user NUMBER, p_result OUT VARCHAR2);

  /* For the admin: they may again. p_result: UNBLOCKED or NONE (not blocked, or gone). */
  PROCEDURE unblock(p_user NUMBER, p_result OUT VARCHAR2);

  /* Saves a comment, and gives its writer a number on this report with their first one. The same text by the same person within ten minutes gives the first one back: its answer may have been lost on the way.
     p_result: SAID, SAME, CLEARED (too late), BLOCKED or NONE (the report ended or was never there). No answer at all: the account is gone. */
  PROCEDURE say(p_user NUMBER, p_report NUMBER, p_text VARCHAR2, p_id OUT NUMBER, p_result OUT VARCHAR2);

  /* Deletes a person's own comment. p_result: DELETED or NONE (not theirs, or gone). */
  PROCEDURE unsay(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* Asks the admin to look at a comment. Once per person; doing it again changes nothing. p_result: FLAGGED, OWN or NONE (gone, or its
     report ended). No answer at all: the account is gone. */
  PROCEDURE flag_comment(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* For the admin: deletes anybody's comment. p_result: DELETED or NONE. */
  PROCEDURE delete_comment(p_id NUMBER, p_result OUT VARCHAR2);

  /* "Notify me": this person wants an email when the report changes. They know its state of now. Pressing it again only changes the language.
     p_result: FOLLOWED, CLEARED (too late) or NONE (ended or never there). No answer at all: the account is gone. */
  PROCEDURE follow(p_user NUMBER, p_id NUMBER, p_language VARCHAR2, p_result OUT VARCHAR2);

  /* No more emails about this report. Nothing happens when there were none. */
  PROCEDURE unfollow(p_user NUMBER, p_id NUMBER);

  /* Before an email is sent: whoever gets 1 here sends it, everyone else gets 0. After two minutes without told_follower or
     follower_failed the sender must have stopped, and another one may try. */
  PROCEDURE claim_follower(p_user NUMBER, p_id NUMBER, p_mine OUT NUMBER);

  /* After the email: this person now knows this state, and gets the next email in ten minutes or later. */
  PROCEDURE told_follower(p_user NUMBER, p_id NUMBER, p_state VARCHAR2);

  /* The email was refused. It is tried again after 2, 4, 6 and 8 minutes. After the fifth time this state is left out. */
  PROCEDURE follower_failed(p_user NUMBER, p_id NUMBER, p_state VARCHAR2);

  /* Remembers that a mail to the admin counted these comments. */
  PROCEDURE told_comments(p_ids VARCHAR2);

  /* Remembers that a mail to the admin counted these reports. */
  PROCEDURE told(p_ids VARCHAR2);

  /* Call it before an account is deleted, in the same transaction. Reports that someone confirmed stay, and so do the person's votes on others,
     both without the person. */
  PROCEDURE forget(p_user NUMBER);

  /* Deletes reports that ended more than a day ago, flagged or disputed ones and those with a flagged comment after 7 days, and hidden
     ones after 30. Their comments go with them. Who wanted emails about a report is forgotten a day after it ended, also when the report stays.
     At most 5,000 each time: the API gives up after 8 seconds, and after a long pause there can be very many. */
  PROCEDURE remove_old;
END report_rules;
/

CREATE OR REPLACE PACKAGE BODY report_rules AS
  -- False when the account is gone. Until the transaction ends, it cannot be deleted by someone else.
  FUNCTION locked(p_user NUMBER) RETURN BOOLEAN IS
    v_id app_user.id%TYPE;
  BEGIN
    SELECT id INTO v_id FROM app_user WHERE id = p_user FOR UPDATE;
    RETURN TRUE;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN RETURN FALSE;
  END locked;

  -- Ask this again after waiting for a report's lock. Oracle then looks at the new row, but SYSTIMESTAMP in that query can still be
  -- the time before the wait, and a report that was hidden or withdrawn meanwhile would seem to be active.
  FUNCTION over(r report%ROWTYPE) RETURN BOOLEAN IS
  BEGIN
    RETURN r.hidden_at IS NOT NULL OR r.ends_at <= SYSTIMESTAMP;
  END over;

  -- Ask this after locking the report: nobody can then flag another one.
  FUNCTION comment_flagged(p_report NUMBER) RETURN BOOLEAN IS
    v_flagged NUMBER;
  BEGIN
    SELECT COUNT(flagged_at) INTO v_flagged FROM report_comment WHERE report_id = p_report;
    RETURN v_flagged > 0;
  END comment_flagged;

  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC IS
    c_degree CONSTANT NUMBER := 111195;
    v_up     NUMBER := (p_lat2 - p_lat1) * c_degree;
    v_across NUMBER := (p_lng2 - p_lng1) * c_degree * COS((p_lat1 + p_lat2) / 2 * ACOS(-1) / 180);
  BEGIN
    RETURN SQRT(v_up * v_up + v_across * v_across);
  END metres;

  -- Ask this after locking the person: then a block that is being given at this moment is seen.
  FUNCTION blocked(p_user NUMBER) RETURN BOOLEAN IS
    v_at app_user.blocked_at%TYPE;
  BEGIN
    SELECT blocked_at INTO v_at FROM app_user WHERE id = p_user;
    RETURN v_at IS NOT NULL;
  END blocked;

  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2, p_blocked OUT NUMBER) IS
    v_radius report_type.radius_m%TYPE;
    v_hours  report_type.hours%TYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    IF blocked(p_user) THEN p_blocked := 1; RETURN; END IF;
    -- From here on nobody else can post this type, so nothing can appear between looking and saving.
    SELECT radius_m, hours INTO v_radius, v_hours FROM report_type WHERE code = p_type FOR UPDATE;

    SELECT LISTAGG(id, ',') WITHIN GROUP (ORDER BY away, id) INTO p_near
    FROM (SELECT r.id, metres(p_latitude, p_longitude, r.latitude, r.longitude) AS away
          FROM report r
          WHERE r.type_code = p_type AND r.ends_at > SYSTIMESTAMP
            AND r.cleared_at IS NULL -- it can happen again at the same spot
            AND INSTR(',' || p_different || ',', ',' || r.id || ',') = 0
            AND metres(p_latitude, p_longitude, r.latitude, r.longitude) <= v_radius
          ORDER BY away, r.id FETCH FIRST 20 ROWS ONLY);
    IF p_near IS NOT NULL THEN RETURN; END IF;

    INSERT INTO report (type_code, user_id, latitude, longitude, ends_at, sample)
    VALUES (p_type, p_user, p_latitude, p_longitude, SYSTIMESTAMP + NUMTODSINTERVAL(v_hours, 'HOUR'), (SELECT sample FROM app_user WHERE id = p_user))
    RETURNING id INTO p_id;
    FOR i IN 1 .. REGEXP_COUNT(p_areas, '[^,]+') LOOP
      INSERT INTO report_area (report_id, division_code) VALUES (p_id, REGEXP_SUBSTR(p_areas, '[^,]+', 1, i));
    END LOOP;
  END post;

  PROCEDURE vote(p_user NUMBER, p_id NUMBER, p_vote VARCHAR2, p_result OUT VARCHAR2) IS
    c_enough CONSTANT NUMBER := 3; -- people, for confirmed, disputed and cleared
    c_hour   CONSTANT INTERVAL DAY TO SECOND := INTERVAL '1' HOUR; -- how long a disputed or cleared report stays, at most
    r          report%ROWTYPE;
    v_mine     report_vote%ROWTYPE; -- all empty when this is the person's first vote on the report
    v_own      BOOLEAN;
    v_alone    BOOLEAN;
    v_not_true NUMBER;
    v_cleared  NUMBER;
    v_hours    report_type.hours%TYPE;
    v_now      TIMESTAMP WITH TIME ZONE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    IF blocked(p_user) THEN p_result := 'BLOCKED'; RETURN; END IF;
    BEGIN
      -- From here on the votes on this report are counted one after the other.
      SELECT * INTO r FROM report WHERE id = p_id AND ends_at > SYSTIMESTAMP FOR UPDATE;
    EXCEPTION
      WHEN NO_DATA_FOUND THEN p_result := 'NONE'; RETURN;
    END;
    IF over(r) THEN p_result := 'NONE'; RETURN; END IF;
    BEGIN
      SELECT * INTO v_mine FROM report_vote WHERE report_id = p_id AND user_id = p_user;
    EXCEPTION
      WHEN NO_DATA_FOUND THEN NULL;
    END;
    -- The same vote again changes nothing, and is no error: the first answer may have been lost on the way.
    IF v_mine.vote = p_vote THEN
      p_result := 'COUNTED';
      RETURN;
    END IF;
    IF r.cleared_at IS NOT NULL THEN p_result := 'CLEARED'; RETURN; END IF;
    v_own := r.user_id IS NOT NULL AND r.user_id = p_user;
    IF v_own AND p_vote <> 'CLEARED' THEN p_result := 'OWN'; RETURN; END IF;

    v_now := SYSTIMESTAMP;
    v_alone := v_own AND r.last_confirmed_at IS NULL; -- nobody else ever confirmed it
    IF v_mine.id IS NULL THEN
      INSERT INTO report_vote (report_id, user_id, vote) VALUES (p_id, p_user, p_vote) RETURNING id, extended INTO v_mine.id, v_mine.extended;
    ELSE
      UPDATE report_vote SET vote = p_vote WHERE id = v_mine.id;
    END IF;
    IF p_vote = 'SEEN' AND v_mine.extended = 0 THEN
      UPDATE report_vote SET extended = 1 WHERE id = v_mine.id;
      r.last_confirmed_at := v_now;
    END IF;

    SELECT COUNT(CASE vote WHEN 'SEEN' THEN 1 END), COUNT(CASE vote WHEN 'NOT_TRUE' THEN 1 END), COUNT(CASE vote WHEN 'CLEARED' THEN 1 END)
    INTO r.confirmations, v_not_true, v_cleared FROM report_vote WHERE report_id = p_id;

    IF v_not_true >= c_enough AND v_not_true > r.confirmations THEN
      r.disputed_at := NVL(r.disputed_at, v_now);
    ELSE
      r.disputed_at := NULL;
      IF r.confirmations >= c_enough THEN r.confirmed_at := NVL(r.confirmed_at, v_now); END IF; -- and it stays
    END IF;
    IF v_alone OR v_cleared >= c_enough THEN r.cleared_at := v_now; END IF;

    -- Always worked out from the start, so the normal end comes back when a dispute is over.
    SELECT hours INTO v_hours FROM report_type WHERE code = r.type_code;
    r.ends_at := NVL(r.last_confirmed_at, r.posted_at) + NUMTODSINTERVAL(v_hours, 'HOUR');
    IF r.disputed_at IS NOT NULL THEN r.ends_at := LEAST(r.ends_at, r.disputed_at + c_hour); END IF;
    IF r.cleared_at IS NOT NULL THEN r.ends_at := LEAST(r.ends_at, r.cleared_at + c_hour); END IF;

    UPDATE report SET confirmations = r.confirmations, last_confirmed_at = r.last_confirmed_at, confirmed_at = r.confirmed_at,
      disputed_at = r.disputed_at, cleared_at = r.cleared_at, ends_at = r.ends_at WHERE id = p_id;
    p_result := 'COUNTED';
  END vote;

  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    -- Waits for a confirmation or a flag that is being saved at this moment, and then sees it.
    SELECT * INTO r FROM report WHERE id = p_id AND user_id = p_user AND ends_at > SYSTIMESTAMP FOR UPDATE;
    IF over(r) THEN
      p_result := 'NONE';
    -- Not the count: that goes down again when someone changes their vote.
    ELSIF r.last_confirmed_at IS NOT NULL THEN
      p_result := 'CONFIRMED';
    ELSIF r.flagged_at IS NOT NULL OR r.disputed_at IS NOT NULL OR comment_flagged(p_id) THEN
      UPDATE report SET ends_at = SYSTIMESTAMP WHERE id = p_id;
      p_result := 'DELETED';
    ELSE
      DELETE FROM report WHERE id = p_id;
      p_result := 'DELETED';
    END IF;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END withdraw;

  PROCEDURE flag(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    BEGIN
      SELECT * INTO r FROM report WHERE id = p_id AND ends_at > SYSTIMESTAMP FOR UPDATE;
    EXCEPTION
      WHEN NO_DATA_FOUND THEN p_result := 'NONE'; RETURN;
    END;
    IF over(r) THEN p_result := 'NONE'; RETURN; END IF;
    IF r.user_id = p_user THEN p_result := 'OWN'; RETURN; END IF;
    INSERT INTO report_flag (report_id, user_id)
    SELECT p_id, p_user FROM dual WHERE NOT EXISTS (SELECT 1 FROM report_flag WHERE report_id = p_id AND user_id = p_user);
    UPDATE report SET flagged_at = SYSTIMESTAMP WHERE id = p_id AND flagged_at IS NULL;
    p_result := 'FLAGGED';
  END flag;

  PROCEDURE hide(p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    SELECT * INTO r FROM report WHERE id = p_id FOR UPDATE;
    IF r.hidden_at IS NOT NULL THEN p_result := 'SAME'; RETURN; END IF;
    -- It ends now, so everything that looks for active reports leaves it out.
    UPDATE report SET hidden_at = SYSTIMESTAMP, ends_at = LEAST(ends_at, SYSTIMESTAMP) WHERE id = p_id;
    p_result := 'HIDDEN';
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END hide;

  PROCEDURE block(p_user NUMBER, p_result OUT VARCHAR2) IS
  BEGIN
    IF NOT locked(p_user) THEN
      p_result := 'NONE';
    ELSIF blocked(p_user) THEN
      p_result := 'SAME';
    ELSE
      UPDATE app_user SET blocked_at = SYSTIMESTAMP WHERE id = p_user;
      p_result := 'BLOCKED';
    END IF;
  END block;

  PROCEDURE unblock(p_user NUMBER, p_result OUT VARCHAR2) IS
  BEGIN
    IF locked(p_user) AND blocked(p_user) THEN
      UPDATE app_user SET blocked_at = NULL WHERE id = p_user;
      p_result := 'UNBLOCKED';
    ELSE
      p_result := 'NONE';
    END IF;
  END unblock;

  PROCEDURE say(p_user NUMBER, p_report NUMBER, p_text VARCHAR2, p_id OUT NUMBER, p_result OUT VARCHAR2) IS
    r        report%ROWTYPE;
    v_member report_comment.member_no%TYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    IF blocked(p_user) THEN p_result := 'BLOCKED'; RETURN; END IF;
    BEGIN
      SELECT * INTO r FROM report WHERE id = p_report AND ends_at > SYSTIMESTAMP FOR UPDATE;
    EXCEPTION
      WHEN NO_DATA_FOUND THEN p_result := 'NONE'; RETURN;
    END;
    IF over(r) THEN p_result := 'NONE'; RETURN; END IF;
    -- The person is locked, so the same text sent twice at once comes here one after the other.
    SELECT MAX(id) INTO p_id FROM report_comment
    WHERE report_id = p_report AND user_id = p_user AND text = p_text AND posted_at > SYSTIMESTAMP - INTERVAL '10' MINUTE;
    IF p_id IS NOT NULL THEN p_result := 'SAME'; RETURN; END IF;
    IF r.cleared_at IS NOT NULL THEN p_result := 'CLEARED'; RETURN; END IF;
    -- Who posted the report is shown as that and needs no number. The report is locked, so two new people get two numbers.
    IF r.user_id = p_user THEN
      v_member := NULL;
    ELSE
      SELECT MAX(member_no) INTO v_member FROM report_comment WHERE report_id = p_report AND user_id = p_user;
      IF v_member IS NULL THEN
        UPDATE report SET members = members + 1 WHERE id = p_report RETURNING members INTO v_member;
      END IF;
    END IF;
    INSERT INTO report_comment (report_id, user_id, member_no, text) VALUES (p_report, p_user, v_member, p_text) RETURNING id INTO p_id;
    p_result := 'SAID';
  END say;

  PROCEDURE unsay(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
  BEGIN
    DELETE FROM report_comment WHERE id = p_id AND user_id = p_user;
    p_result := CASE SQL%ROWCOUNT WHEN 0 THEN 'NONE' ELSE 'DELETED' END;
  END unsay;

  PROCEDURE flag_comment(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
    c report_comment%ROWTYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    -- The report before the comment, as when a report is deleted with all its comments.
    SELECT * INTO r FROM report WHERE id = (SELECT report_id FROM report_comment WHERE id = p_id) AND ends_at > SYSTIMESTAMP FOR UPDATE;
    IF over(r) THEN p_result := 'NONE'; RETURN; END IF;
    SELECT * INTO c FROM report_comment WHERE id = p_id FOR UPDATE;
    IF c.user_id = p_user THEN p_result := 'OWN'; RETURN; END IF;
    INSERT INTO comment_flag (comment_id, user_id)
    SELECT p_id, p_user FROM dual WHERE NOT EXISTS (SELECT 1 FROM comment_flag WHERE comment_id = p_id AND user_id = p_user);
    UPDATE report_comment SET flagged_at = SYSTIMESTAMP WHERE id = p_id AND flagged_at IS NULL;
    p_result := 'FLAGGED';
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END flag_comment;

  PROCEDURE delete_comment(p_id NUMBER, p_result OUT VARCHAR2) IS
  BEGIN
    DELETE FROM report_comment WHERE id = p_id;
    p_result := CASE SQL%ROWCOUNT WHEN 0 THEN 'NONE' ELSE 'DELETED' END;
  END delete_comment;

  PROCEDURE follow(p_user NUMBER, p_id NUMBER, p_language VARCHAR2, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    BEGIN
      -- Waits for a vote that is being saved at this moment, so that the state below is not already an old one.
      SELECT * INTO r FROM report WHERE id = p_id AND ends_at > SYSTIMESTAMP FOR UPDATE;
    EXCEPTION
      WHEN NO_DATA_FOUND THEN p_result := 'NONE'; RETURN;
    END;
    IF over(r) THEN p_result := 'NONE'; RETURN; END IF;
    UPDATE report_follow SET language = p_language WHERE report_id = p_id AND user_id = p_user;
    IF SQL%ROWCOUNT = 0 THEN
      IF r.cleared_at IS NOT NULL THEN p_result := 'CLEARED'; RETURN; END IF;
      INSERT INTO report_follow (report_id, user_id, language, told) VALUES (p_id, p_user, p_language,
        CASE WHEN r.disputed_at IS NOT NULL THEN 'DISPUTED' WHEN r.confirmed_at IS NOT NULL THEN 'CONFIRMED' ELSE 'NEW' END);
    END IF;
    p_result := 'FOLLOWED';
  END follow;

  PROCEDURE unfollow(p_user NUMBER, p_id NUMBER) IS
  BEGIN
    DELETE FROM report_follow WHERE report_id = p_id AND user_id = p_user;
  END unfollow;

  PROCEDURE claim_follower(p_user NUMBER, p_id NUMBER, p_mine OUT NUMBER) IS
  BEGIN
    UPDATE report_follow SET not_before = SYSTIMESTAMP + INTERVAL '2' MINUTE WHERE report_id = p_id AND user_id = p_user AND not_before <= SYSTIMESTAMP;
    p_mine := SQL%ROWCOUNT;
  END claim_follower;

  PROCEDURE told_follower(p_user NUMBER, p_id NUMBER, p_state VARCHAR2) IS
  BEGIN
    UPDATE report_follow SET told = p_state, tries = 0, not_before = SYSTIMESTAMP + INTERVAL '10' MINUTE WHERE report_id = p_id AND user_id = p_user;
  END told_follower;

  PROCEDURE follower_failed(p_user NUMBER, p_id NUMBER, p_state VARCHAR2) IS
    c_tries CONSTANT NUMBER := 5;
  BEGIN
    UPDATE report_follow SET told = CASE WHEN tries + 1 >= c_tries THEN p_state ELSE told END,
      not_before = SYSTIMESTAMP + NUMTODSINTERVAL(2 * (tries + 1), 'MINUTE'),
      tries = CASE WHEN tries + 1 >= c_tries THEN 0 ELSE tries + 1 END WHERE report_id = p_id AND user_id = p_user;
  END follower_failed;

  PROCEDURE told_comments(p_ids VARCHAR2) IS
  BEGIN
    FOR i IN 1 .. REGEXP_COUNT(p_ids, '[^,]+') LOOP
      UPDATE report_comment SET admin_told_at = SYSTIMESTAMP WHERE id = TO_NUMBER(REGEXP_SUBSTR(p_ids, '[^,]+', 1, i));
    END LOOP;
  END told_comments;

  PROCEDURE told(p_ids VARCHAR2) IS
  BEGIN
    FOR i IN 1 .. REGEXP_COUNT(p_ids, '[^,]+') LOOP
      UPDATE report SET admin_told_at = SYSTIMESTAMP WHERE id = TO_NUMBER(REGEXP_SUBSTR(p_ids, '[^,]+', 1, i));
    END LOOP;
  END told;

  PROCEDURE forget(p_user NUMBER) IS
    v_ids SYS.ODCINUMBERLIST;
  BEGIN
    -- The lock stops a post that is being made at this moment from staying behind.
    IF locked(p_user) THEN
      -- Everything this deletion touches, always in the same order: two people who voted on each other's reports can go at once.
      SELECT id BULK COLLECT INTO v_ids FROM report
      WHERE user_id = p_user OR id IN (SELECT report_id FROM report_vote WHERE user_id = p_user)
        OR id IN (SELECT report_id FROM report_flag WHERE user_id = p_user)
        OR id IN (SELECT report_id FROM report_comment WHERE user_id = p_user)
        OR id IN (SELECT report_id FROM report_follow WHERE user_id = p_user)
        OR id IN (SELECT c.report_id FROM report_comment c JOIN comment_flag f ON f.comment_id = c.id WHERE f.user_id = p_user) ORDER BY id FOR UPDATE;
      DELETE FROM report WHERE user_id = p_user AND last_confirmed_at IS NULL;
    END IF;
  END forget;

  PROCEDURE remove_old IS
  BEGIN
    DELETE FROM report r WHERE ROWNUM <= 5000 AND (hidden_at < SYSTIMESTAMP - INTERVAL '30' DAY
      OR hidden_at IS NULL AND ends_at < SYSTIMESTAMP - INTERVAL '1' DAY
        AND (flagged_at IS NULL AND disputed_at IS NULL AND NOT EXISTS (SELECT 1 FROM report_comment c WHERE c.report_id = r.id AND c.flagged_at IS NOT NULL)
          OR ends_at < SYSTIMESTAMP - INTERVAL '7' DAY));
    -- Of those that stay for the admin: nobody gets an email about them any more.
    DELETE FROM report_follow f WHERE EXISTS (SELECT 1 FROM report r WHERE r.id = f.report_id AND r.ends_at < SYSTIMESTAMP - INTERVAL '1' DAY);
  END remove_old;
END report_rules;
/

GRANT EXECUTE ON report_rules TO warnings_app;
