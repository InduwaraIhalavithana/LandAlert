-- The rules that must be right when two people act at the same moment. Flyway runs this file again whenever it changes.
-- It works with the rights of the owner, so the API needs none on the tables. Nothing here commits: the caller's transaction does.
-- Locks are always taken in this order: the person, then the type or the report.
CREATE OR REPLACE PACKAGE report_rules AS
  /* Metres between two spots. Right to about 1 m within a few kilometres. */
  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC;

  /* Makes a report, marked as a sample when the person is one. When the same type is already marked close by, it makes none and p_near lists those reports,
     leaving out the ones the person already said are something else (p_different). p_blocked is 1 when the person may not post.
     No answer at all: the account is gone. */
  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2, p_blocked OUT NUMBER);

  /* Saves or changes a person's vote (SEEN, NOT_TRUE or CLEARED) and moves the report to its new state and end time.
     p_result: COUNTED, SAVED (a new account: it does not count), OWN (only CLEARED is possible on one's own), CLEARED (too late),
     BLOCKED (the person may not vote) or NONE (ended or never there). No answer at all: the account is gone. */
  PROCEDURE vote(p_user NUMBER, p_id NUMBER, p_vote VARCHAR2, p_result OUT VARCHAR2);

  /* Deletes a person's own report, unless someone confirmed it or the admin sent an alert about it. A flagged or disputed one only ends, so that the admin can still judge it.
     p_result: DELETED, CONFIRMED (too late, one of the two) or NONE (not theirs, ended or never there). */
  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* Tells the admin that a report is bad. Changes nothing for anyone else. p_result: FLAGGED (also the second time), OWN or NONE.
     No answer at all: the account is gone. */
  PROCEDURE flag(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* For the admin: takes a report away from everyone, also one that has ended already. p_reason: FAKE gives the poster a strike,
     MISTAKE does not. p_result: HIDDEN, SAME (it was hidden for this reason before), OTHER (for the other one) or NONE. */
  PROCEDURE hide(p_id NUMBER, p_reason VARCHAR2, p_result OUT VARCHAR2);

  /* For the admin: a report hidden as fake was only a mistake. It stays hidden, and its strike is taken away if there still is one.
     p_result: CORRECTED, SAME (it was hidden as a mistake already) or NONE (not hidden, or gone). */
  PROCEDURE correct(p_id NUMBER, p_result OUT VARCHAR2);

  /* For the admin: sends the alert now, for a report that is not confirmed yet. Changes nothing on the map. p_result: APPROVED,
     SAME (the admin did so before), NO (confirmed, disputed, cleared or a sample) or NONE (ended, hidden or never there). */
  PROCEDURE approve(p_id NUMBER, p_result OUT VARCHAR2);

  /* 1 when a person has so many strikes that they may not post or vote, otherwise 0. */
  FUNCTION blocked(p_user NUMBER) RETURN NUMBER;

  /* For the admin: takes all strikes of a blocked person away. p_result: UNBLOCKED or NONE (not blocked, or gone). */
  PROCEDURE unblock(p_user NUMBER, p_result OUT VARCHAR2);

  /* Remembers that a mail to the admin counted these reports. */
  PROCEDURE told(p_ids VARCHAR2);

  /* Call it before an account is deleted, in the same transaction. Reports that someone confirmed or the admin sent an alert about stay, and so do
     the person's votes on others, both without the person. */
  PROCEDURE forget(p_user NUMBER);

  /* Deletes reports that ended more than a day ago, flagged or disputed ones after 7 days and hidden ones after 30. Strikes stay.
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

  -- People have to be told: that it is confirmed or approved (WARNING), and afterwards, only when they were told that, that it is over (CLEARED) or was
  -- wrong (HIDDEN). Each once. The sending comes later, outside of this lock. Nobody is ever told about a sample.
  PROCEDURE tell(r report%ROWTYPE, p_kind VARCHAR2) IS
  BEGIN
    INSERT INTO alert (report_id, kind)
    SELECT r.id, p_kind FROM dual WHERE r.sample = 0 AND NOT EXISTS (SELECT 1 FROM alert WHERE report_id = r.id AND kind = p_kind)
      AND (p_kind = 'WARNING' OR EXISTS (SELECT 1 FROM alert WHERE report_id = r.id AND kind = 'WARNING'));
  END tell;

  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC IS
    c_degree CONSTANT NUMBER := 111195;
    v_up     NUMBER := (p_lat2 - p_lat1) * c_degree;
    v_across NUMBER := (p_lng2 - p_lng1) * c_degree * COS((p_lat1 + p_lat2) / 2 * ACOS(-1) / 180);
  BEGIN
    RETURN SQRT(v_up * v_up + v_across * v_across);
  END metres;

  FUNCTION blocked(p_user NUMBER) RETURN NUMBER IS
    c_strikes CONSTANT NUMBER := 3;
    v_strikes NUMBER;
  BEGIN
    SELECT COUNT(*) INTO v_strikes FROM strike WHERE user_id = p_user;
    RETURN CASE WHEN v_strikes >= c_strikes THEN 1 ELSE 0 END;
  END blocked;

  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2, p_blocked OUT NUMBER) IS
    v_radius report_type.radius_m%TYPE;
    v_hours  report_type.hours%TYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    -- After the lock: a strike that is being given at this moment is seen.
    p_blocked := blocked(p_user);
    IF p_blocked = 1 THEN RETURN; END IF;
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
    v_before   BOOLEAN; -- it was confirmed before this vote
    v_not_true NUMBER;
    v_cleared  NUMBER;
    v_hours    report_type.hours%TYPE;
    v_now      TIMESTAMP WITH TIME ZONE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    IF blocked(p_user) = 1 THEN p_result := 'BLOCKED'; RETURN; END IF;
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
      p_result := CASE v_mine.counts WHEN 1 THEN 'COUNTED' ELSE 'SAVED' END;
      RETURN;
    END IF;
    IF r.cleared_at IS NOT NULL THEN p_result := 'CLEARED'; RETURN; END IF;
    v_own := r.user_id IS NOT NULL AND r.user_id = p_user;
    IF v_own AND p_vote <> 'CLEARED' THEN p_result := 'OWN'; RETURN; END IF;

    v_now := SYSTIMESTAMP;
    v_before := r.confirmed_at IS NOT NULL;
    v_alone := v_own AND r.last_confirmed_at IS NULL AND r.approved_at IS NULL; -- nobody else ever counted on it
    IF v_mine.id IS NULL THEN
      SELECT CASE WHEN created_at <= v_now - INTERVAL '1' DAY THEN 1 ELSE 0 END INTO v_mine.counts FROM app_user WHERE id = p_user;
      IF v_alone THEN v_mine.counts := 1; END IF; -- they could also delete it
      INSERT INTO report_vote (report_id, user_id, vote, counts) VALUES (p_id, p_user, p_vote, v_mine.counts) RETURNING id, extended INTO v_mine.id, v_mine.extended;
    ELSE
      UPDATE report_vote SET vote = p_vote WHERE id = v_mine.id;
    END IF;
    IF p_vote = 'SEEN' AND v_mine.counts = 1 AND v_mine.extended = 0 THEN
      UPDATE report_vote SET extended = 1 WHERE id = v_mine.id;
      r.last_confirmed_at := v_now;
    END IF;

    SELECT COUNT(CASE vote WHEN 'SEEN' THEN 1 END), COUNT(CASE vote WHEN 'NOT_TRUE' THEN 1 END), COUNT(CASE vote WHEN 'CLEARED' THEN 1 END)
    INTO r.confirmations, v_not_true, v_cleared FROM report_vote WHERE report_id = p_id AND counts = 1;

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
    -- By what it is now: one changed vote can end a dispute, confirm and clear it all at once.
    IF r.cleared_at IS NOT NULL THEN tell(r, 'CLEARED');
    ELSIF r.confirmed_at IS NOT NULL AND NOT v_before THEN tell(r, 'WARNING'); END IF;
    p_result := CASE v_mine.counts WHEN 1 THEN 'COUNTED' ELSE 'SAVED' END;
  END vote;

  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    -- Waits for a confirmation or a flag that is being saved at this moment, and then sees it.
    SELECT * INTO r FROM report WHERE id = p_id AND user_id = p_user AND ends_at > SYSTIMESTAMP FOR UPDATE;
    IF over(r) THEN
      p_result := 'NONE';
    -- Not the count: that goes down again when someone changes their vote.
    ELSIF r.last_confirmed_at IS NOT NULL OR r.approved_at IS NOT NULL THEN
      p_result := 'CONFIRMED';
    ELSIF r.flagged_at IS NOT NULL OR r.disputed_at IS NOT NULL THEN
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

  PROCEDURE hide(p_id NUMBER, p_reason VARCHAR2, p_result OUT VARCHAR2) IS
    r        report%ROWTYPE;
    v_poster report.user_id%TYPE;
  BEGIN
    -- The person is locked before the report, as everywhere. If their account goes meanwhile, the report has no person below.
    SELECT user_id INTO v_poster FROM report WHERE id = p_id;
    IF v_poster IS NOT NULL AND NOT locked(v_poster) THEN v_poster := NULL; END IF;
    SELECT * INTO r FROM report WHERE id = p_id FOR UPDATE;
    IF r.hidden_at IS NOT NULL THEN
      p_result := CASE r.hidden_reason WHEN p_reason THEN 'SAME' ELSE 'OTHER' END;
      RETURN;
    END IF;
    -- It ends now, so everything that looks for active reports leaves it out.
    UPDATE report SET hidden_at = SYSTIMESTAMP, hidden_reason = p_reason, ends_at = LEAST(ends_at, SYSTIMESTAMP) WHERE id = p_id;
    tell(r, 'HIDDEN');
    IF p_reason = 'FAKE' AND r.user_id IS NOT NULL THEN
      INSERT INTO strike (user_id, report_id, type_code, posted_at) VALUES (r.user_id, p_id, r.type_code, r.posted_at);
    END IF;
    p_result := 'HIDDEN';
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END hide;

  PROCEDURE correct(p_id NUMBER, p_result OUT VARCHAR2) IS
    r        report%ROWTYPE;
    v_poster report.user_id%TYPE;
  BEGIN
    -- The person first, as in hide: whoever counts their strikes at this moment waits for this one to go.
    SELECT user_id INTO v_poster FROM report WHERE id = p_id;
    IF v_poster IS NOT NULL AND NOT locked(v_poster) THEN v_poster := NULL; END IF;
    SELECT * INTO r FROM report WHERE id = p_id FOR UPDATE;
    IF r.hidden_at IS NULL THEN
      p_result := 'NONE';
    ELSIF r.hidden_reason = 'MISTAKE' THEN
      p_result := 'SAME';
    ELSE
      -- Not hidden_at: how long the report is kept counts from there.
      UPDATE report SET hidden_reason = 'MISTAKE' WHERE id = p_id;
      DELETE FROM strike WHERE report_id = p_id;
      p_result := 'CORRECTED';
    END IF;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END correct;

  PROCEDURE approve(p_id NUMBER, p_result OUT VARCHAR2) IS
    r report%ROWTYPE;
  BEGIN
    -- Waits for a vote that is being saved at this moment, and then sees what became of the report.
    SELECT * INTO r FROM report WHERE id = p_id FOR UPDATE;
    IF over(r) THEN
      p_result := 'NONE';
    ELSIF r.approved_at IS NOT NULL THEN
      p_result := 'SAME';
    ELSIF r.sample = 1 OR r.confirmed_at IS NOT NULL OR r.disputed_at IS NOT NULL OR r.cleared_at IS NOT NULL THEN
      p_result := 'NO';
    ELSE
      UPDATE report SET approved_at = SYSTIMESTAMP WHERE id = p_id;
      tell(r, 'WARNING');
      p_result := 'APPROVED';
    END IF;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END approve;

  PROCEDURE unblock(p_user NUMBER, p_result OUT VARCHAR2) IS
  BEGIN
    IF locked(p_user) AND blocked(p_user) = 1 THEN
      DELETE FROM strike WHERE user_id = p_user;
      p_result := 'UNBLOCKED';
    ELSE
      p_result := 'NONE';
    END IF;
  END unblock;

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
        OR id IN (SELECT report_id FROM report_flag WHERE user_id = p_user) ORDER BY id FOR UPDATE;
      DELETE FROM report WHERE user_id = p_user AND last_confirmed_at IS NULL AND approved_at IS NULL;
    END IF;
  END forget;

  PROCEDURE remove_old IS
  BEGIN
    DELETE FROM report WHERE ROWNUM <= 5000 AND (hidden_at < SYSTIMESTAMP - INTERVAL '30' DAY
      OR hidden_at IS NULL AND ends_at < SYSTIMESTAMP - INTERVAL '1' DAY
        AND (flagged_at IS NULL AND disputed_at IS NULL OR ends_at < SYSTIMESTAMP - INTERVAL '7' DAY));
  END remove_old;
END report_rules;
/

GRANT EXECUTE ON report_rules TO warnings_app;
