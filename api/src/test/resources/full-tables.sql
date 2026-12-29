-- Fills the tables to see whether the queries stay fast: {people} people, 10 warnings each, 3 votes and 3 comments on each warning.
-- {active} of 100 warnings are still active. Straight into the tables and not through report_rules, so only the sizes are realistic.
-- Everything is marked as a sample, so removing the sample data removes it. Only for a throwaway database.
BEGIN
  DBMS_RANDOM.SEED(117);
  INSERT INTO app_user (email, password_hash, created_at, sample)
  SELECT 'load' || LEVEL || '@example.com', 'none', SYSTIMESTAMP - 60, 1 FROM dual CONNECT BY LEVEL <= {people};
  UPDATE app_user SET blocked_at = SYSTIMESTAMP - 1 WHERE email LIKE 'load%' AND MOD(TO_NUMBER(REGEXP_SUBSTR(email, '[0-9]+')), 50) = 0;

  -- The ended ones ended at some moment of the last 28 days, one in fifty was flagged, one in fifty hidden.
  INSERT INTO report (type_code, user_id, latitude, longitude, posted_at, confirmations, last_confirmed_at, confirmed_at, ends_at, flagged_at, hidden_at, sample)
  SELECT t.code, r.id, r.latitude, r.longitude, r.ends_at - INTERVAL '6' HOUR, 3, r.ends_at - INTERVAL '5' HOUR, r.ends_at - INTERVAL '5' HOUR, r.ends_at,
    CASE WHEN r.k BETWEEN 0 AND 1 THEN r.ends_at - INTERVAL '4' HOUR END, CASE WHEN r.k = 0 AND r.ended = 1 THEN r.ends_at END, 1
  -- ROWNUM keeps this a step of its own. Otherwise every use of ends_at would draw another random time.
  FROM (SELECT q.*, ROWNUM AS step, SYSTIMESTAMP + NUMTODSINTERVAL(CASE ended WHEN 1 THEN -DBMS_RANDOM.VALUE(1, 40000) ELSE DBMS_RANDOM.VALUE(60, 350) END, 'MINUTE') AS ends_at
    FROM (SELECT u.id, ROWNUM AS line, MOD(ROWNUM, 50) AS k, ROUND(DBMS_RANDOM.VALUE(6.5, 9), 4) AS latitude, ROUND(DBMS_RANDOM.VALUE(80, 81), 4) AS longitude,
            CASE WHEN DBMS_RANDOM.VALUE(0, 100) < {active} THEN 0 ELSE 1 END AS ended
          FROM app_user u CROSS JOIN (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 10) n WHERE u.email LIKE 'load%') q) r
  JOIN (SELECT code, ROW_NUMBER() OVER (ORDER BY code) - 1 AS n FROM report_type) t ON t.n = MOD(r.line, 7);
  INSERT INTO report_area (report_id, division_code)
  SELECT r.id, d.code FROM (SELECT id, MOD(ROWNUM, 340) AS n FROM report WHERE sample = 1) r
  JOIN (SELECT code, ROW_NUMBER() OVER (ORDER BY code) - 1 AS n FROM division) d ON d.n = r.n;

  INSERT INTO report_vote (report_id, user_id, vote, extended)
  SELECT r.id, u.id, 'SEEN', 1 FROM (SELECT id, ROWNUM AS line FROM report WHERE sample = 1) r CROSS JOIN (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 3) n
  JOIN (SELECT id, ROW_NUMBER() OVER (ORDER BY id) - 1 AS line FROM app_user WHERE email LIKE 'load%') u ON u.line = MOD(r.line * 7 + n.n * 13, {people});
  INSERT INTO report_flag (report_id, user_id)
  SELECT r.id, (SELECT MIN(id) FROM app_user WHERE email LIKE 'load%') + MOD(r.id, 100) FROM report r WHERE r.sample = 1 AND r.flagged_at IS NOT NULL;
  INSERT INTO report_comment (report_id, user_id, member_no, text, posted_at, flagged_at)
  SELECT v.report_id, v.user_id, ROW_NUMBER() OVER (PARTITION BY v.report_id ORDER BY v.id), RPAD('Comment ' || v.id || ' ', 100, 'x'), SYSTIMESTAMP, CASE WHEN MOD(v.id, 50) = 0 THEN SYSTIMESTAMP END
  FROM report_vote v JOIN report r ON r.id = v.report_id WHERE r.sample = 1;
  -- Everyone who voted on an active one wants emails; one in ten does not know yet that it was confirmed.
  INSERT INTO report_follow (report_id, user_id, language, told)
  SELECT v.report_id, v.user_id, 'si', CASE WHEN MOD(v.id, 10) = 0 THEN 'NEW' ELSE 'CONFIRMED' END
  FROM report_vote v JOIN report r ON r.id = v.report_id WHERE r.sample = 1 AND r.ends_at > SYSTIMESTAMP;
  UPDATE report SET members = 3 WHERE sample = 1;
  INSERT INTO comment_flag (comment_id, user_id)
  SELECT c.id, (SELECT MIN(id) FROM app_user WHERE email LIKE 'load%') + MOD(c.id, 100) FROM report_comment c JOIN report r ON r.id = c.report_id
  WHERE r.sample = 1 AND c.flagged_at IS NOT NULL;
  COMMIT;
  DBMS_STATS.GATHER_SCHEMA_STATS(USER);
END;
