WHENEVER SQLERROR EXIT FAILURE
SET SERVEROUTPUT ON PAGESIZE 50 LINESIZE 200 FEEDBACK OFF TAB OFF
COLUMN name_en FORMAT A20
COLUMN name_si FORMAT A20
COLUMN name_ta FORMAT A20
SELECT code, name_en, name_si, name_ta FROM division WHERE code IN ('LK-1103','LK-9106','LK-5221') ORDER BY code;
CREATE OR REPLACE PACKAGE match_division AS
  -- Gives the code, or raises an error when the name is unknown (20001) or shared (20002). It never guesses.
  FUNCTION code_of(p_name VARCHAR2) RETURN VARCHAR2;
END;
/
CREATE OR REPLACE PACKAGE BODY match_division AS
  FUNCTION code_of(p_name VARCHAR2) RETURN VARCHAR2 IS
    v_code division.code%TYPE;
  BEGIN
    SELECT code INTO v_code FROM division WHERE UPPER(name_en) = UPPER(p_name) OR name_si = p_name OR name_ta = p_name;
    RETURN v_code;
  EXCEPTION
    WHEN NO_DATA_FOUND THEN raise_application_error(-20001, 'Unknown division');
    WHEN TOO_MANY_ROWS THEN raise_application_error(-20002, 'Shared division name');
  END;
END;
/
DECLARE
  v_count NUMBER; v_bad NUMBER;
  PROCEDURE must(p_ok BOOLEAN, p_what VARCHAR2) IS
  BEGIN
    IF p_ok IS NULL OR NOT p_ok THEN raise_application_error(-20999, 'FAILED: ' || p_what); END IF;
    dbms_output.put_line('ok  ' || p_what);
  END;
  FUNCTION error_of(p_name VARCHAR2) RETURN NUMBER IS v VARCHAR2(7);
  BEGIN v := match_division.code_of(p_name); RETURN 0; EXCEPTION WHEN OTHERS THEN RETURN SQLCODE; END;
BEGIN
  SELECT COUNT(*) INTO v_count FROM division;
  must(v_count = 340, '340 divisions');
  SELECT COUNT(*) INTO v_bad FROM division WHERE NOT REGEXP_LIKE(name_si, '[' || UNISTR('\0D80') || '-' || UNISTR('\0DFF') || ']')
    OR NOT REGEXP_LIKE(name_ta, '[' || UNISTR('\0B80') || '-' || UNISTR('\0BFF') || ']');
  must(v_bad = 0, 'every Sinhala and Tamil name is stored in its own script');
  must(match_division.code_of('kuruvita') = 'LK-9106', 'English name found');
  must(match_division.code_of(UNISTR('\0D9A\0DD4\0DBB\0DD4\0DC0\0DD2\0DA7')) = 'LK-9106', 'Sinhala name found');
  must(match_division.code_of(UNISTR('\0B95\0BC1\0BB0\0BC1\0BB5\0BBF\0B9F\0BCD\0B9F\0BC8')) = 'LK-9106', 'Tamil name found');
  must(error_of('Atlantis') = -20001, 'unknown name refused');
  must(error_of(UNISTR('\0D9A\0DBD\0DCA\0DB8\0DD4\0DB1\0DDA')) = -20002, 'shared Kalmunai name refused');
END;
/
EXIT
