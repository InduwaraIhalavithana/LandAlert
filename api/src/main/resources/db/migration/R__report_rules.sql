-- The rules that must be right when two people act at the same moment. Flyway runs this file again whenever it changes.
-- It works with the rights of the owner, so the API needs none on the tables. Nothing here commits: the caller's transaction does.
-- Locks are always taken in this order: the person, then the type or the report.
CREATE OR REPLACE PACKAGE report_rules AS
  /* Metres between two spots. Right to about 1 m within a few kilometres. */
  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC;

  /* Makes a report. When the same type is already marked close by, it makes none and p_near lists those reports,
     leaving out the ones the person already said are something else (p_different). No answer at all: the account is gone. */
  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2);

  /* Deletes a person's own report. p_result: DELETED, CONFIRMED (too late) or NONE (not theirs, ended or never there). */
  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2);

  /* Call it before an account is deleted, in the same transaction. Reports that someone confirmed stay, without the person. */
  PROCEDURE forget(p_user NUMBER);

  /* Deletes reports that ended more than a day ago. */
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

  FUNCTION metres(p_lat1 NUMBER, p_lng1 NUMBER, p_lat2 NUMBER, p_lng2 NUMBER) RETURN NUMBER DETERMINISTIC IS
    c_degree CONSTANT NUMBER := 111195;
    v_up     NUMBER := (p_lat2 - p_lat1) * c_degree;
    v_across NUMBER := (p_lng2 - p_lng1) * c_degree * COS((p_lat1 + p_lat2) / 2 * ACOS(-1) / 180);
  BEGIN
    RETURN SQRT(v_up * v_up + v_across * v_across);
  END metres;

  PROCEDURE post(p_user NUMBER, p_type VARCHAR2, p_latitude NUMBER, p_longitude NUMBER, p_areas VARCHAR2, p_different VARCHAR2,
                 p_id OUT NUMBER, p_near OUT VARCHAR2) IS
    v_radius report_type.radius_m%TYPE;
    v_hours  report_type.hours%TYPE;
  BEGIN
    IF NOT locked(p_user) THEN RETURN; END IF;
    -- From here on nobody else can post this type, so nothing can appear between looking and saving.
    SELECT radius_m, hours INTO v_radius, v_hours FROM report_type WHERE code = p_type FOR UPDATE;

    SELECT LISTAGG(id, ',') WITHIN GROUP (ORDER BY away, id) INTO p_near
    FROM (SELECT r.id, metres(p_latitude, p_longitude, r.latitude, r.longitude) AS away
          FROM report r
          WHERE r.type_code = p_type AND r.ends_at > SYSTIMESTAMP
            AND INSTR(',' || p_different || ',', ',' || r.id || ',') = 0
            AND metres(p_latitude, p_longitude, r.latitude, r.longitude) <= v_radius
          ORDER BY away, r.id FETCH FIRST 20 ROWS ONLY);
    IF p_near IS NOT NULL THEN RETURN; END IF;

    INSERT INTO report (type_code, user_id, latitude, longitude, ends_at)
    VALUES (p_type, p_user, p_latitude, p_longitude, SYSTIMESTAMP + NUMTODSINTERVAL(v_hours, 'HOUR'))
    RETURNING id INTO p_id;
    FOR i IN 1 .. REGEXP_COUNT(p_areas, '[^,]+') LOOP
      INSERT INTO report_area (report_id, division_code) VALUES (p_id, REGEXP_SUBSTR(p_areas, '[^,]+', 1, i));
    END LOOP;
  END post;

  PROCEDURE withdraw(p_user NUMBER, p_id NUMBER, p_result OUT VARCHAR2) IS
    v_confirmations report.confirmations%TYPE;
  BEGIN
    -- Waits for a confirmation that is being saved at this moment, and then sees it.
    SELECT confirmations INTO v_confirmations FROM report
    WHERE id = p_id AND user_id = p_user AND ends_at > SYSTIMESTAMP FOR UPDATE;
    IF v_confirmations > 0 THEN
      p_result := 'CONFIRMED';
    ELSE
      DELETE FROM report WHERE id = p_id;
      p_result := 'DELETED';
    END IF;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN p_result := 'NONE';
  END withdraw;

  PROCEDURE forget(p_user NUMBER) IS
  BEGIN
    -- The lock stops a post that is being made at this moment from staying behind.
    IF locked(p_user) THEN
      DELETE FROM report WHERE user_id = p_user AND confirmations = 0;
    END IF;
  END forget;

  PROCEDURE remove_old IS
  BEGIN
    DELETE FROM report WHERE ends_at < SYSTIMESTAMP - INTERVAL '1' DAY;
  END remove_old;
END report_rules;
/

GRANT EXECUTE ON report_rules TO warnings_app;
