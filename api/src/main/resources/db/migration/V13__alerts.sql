-- What people have to be told about a warning, and each message to each device. report_rules adds the first, the API the second.
-- Both go with the report, about a day after it ends, and a message also goes with its device.
CREATE TABLE alert (
  id         NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT alert_pk PRIMARY KEY,
  report_id  NUMBER(19)       NOT NULL CONSTRAINT alert_report_fk REFERENCES report (id) ON DELETE CASCADE,
  kind       VARCHAR2(7 CHAR) NOT NULL CONSTRAINT alert_kind_ck CHECK (kind IN ('WARNING', 'CLEARED', 'HIDDEN')), -- the last two only after the first
  made_at    TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  planned_at TIMESTAMP WITH TIME ZONE, -- when it was worked out who gets it
  CONSTRAINT alert_once_uq UNIQUE (report_id, kind) -- so nobody is told twice, whatever happens to the votes
);
CREATE INDEX alert_open_ix ON alert (CASE WHEN planned_at IS NULL THEN id END);

CREATE TABLE delivery (
  id          NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT delivery_pk PRIMARY KEY,
  alert_id    NUMBER(19) NOT NULL CONSTRAINT delivery_alert_fk REFERENCES alert (id) ON DELETE CASCADE,
  device_id   NUMBER(19) NOT NULL CONSTRAINT delivery_device_fk REFERENCES device (id) ON DELETE CASCADE,
  place_id    NUMBER(19) CONSTRAINT delivery_place_fk REFERENCES place (id) ON DELETE SET NULL, -- the nearest one of this person, named in the text
  state       VARCHAR2(7 CHAR) DEFAULT 'WAITING' NOT NULL, -- DROPPED: it was over before it could be sent
  tries       NUMBER(3) DEFAULT 0 NOT NULL,
  next_try_at TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  busy_until  TIMESTAMP WITH TIME ZONE, -- it is being sent; after this time whoever did so has stopped
  may_have    NUMBER(1) DEFAULT 0 NOT NULL, -- 1 when a try had no clear answer, so the person may have got it
  answer      NUMBER(3), -- of the push service at the last try; empty when none came
  done_at     TIMESTAMP WITH TIME ZONE,
  CONSTRAINT delivery_once_uq UNIQUE (alert_id, device_id),
  CONSTRAINT delivery_ck CHECK (state IN ('WAITING', 'SENT', 'FAILED', 'DROPPED') AND may_have IN (0, 1)),
  CONSTRAINT delivery_done_ck CHECK (state = 'WAITING' AND done_at IS NULL OR state <> 'WAITING' AND done_at IS NOT NULL)
);
CREATE INDEX delivery_device_ix ON delivery (device_id);
CREATE INDEX delivery_place_ix ON delivery (place_id);
CREATE INDEX delivery_due_ix ON delivery (CASE WHEN state = 'WAITING' THEN next_try_at END);

-- To find the places around a warning.
CREATE INDEX place_latitude_ix ON place (latitude, longitude);

GRANT SELECT, UPDATE (planned_at) ON alert TO warnings_app;
GRANT SELECT, INSERT (alert_id, device_id, place_id), UPDATE (state, tries, next_try_at, busy_until, may_have, answer, done_at) ON delivery TO warnings_app;
