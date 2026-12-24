-- Places a person saves, such as Home. The exact spot is never stored: these columns hold two decimals, about 1 km, and no more.
CREATE TABLE place (
  id         NUMBER(19) GENERATED ALWAYS AS IDENTITY CONSTRAINT place_pk PRIMARY KEY,
  user_id    NUMBER(19)        NOT NULL CONSTRAINT place_user_fk REFERENCES app_user (id) ON DELETE CASCADE,
  name       VARCHAR2(40 CHAR) NOT NULL,
  latitude   NUMBER(4,2)       NOT NULL,
  longitude  NUMBER(5,2)       NOT NULL,
  reach_km   NUMBER(2), -- alerts from this far around the place; empty means its whole area
  created_at TIMESTAMP WITH TIME ZONE DEFAULT SYSTIMESTAMP NOT NULL,
  CONSTRAINT place_reach_ck CHECK (reach_km IN (3, 5, 10))
);
-- Also finds a person's places, and stops a double click from saving the same place twice.
CREATE UNIQUE INDEX place_name_uq ON place (user_id, LOWER(name));

-- The areas are worked out once, from the exact spot. Nearly always one, two where Kalmunai and Kalmunai North overlap.
CREATE TABLE place_area (
  place_id      NUMBER(19)       NOT NULL CONSTRAINT place_area_place_fk REFERENCES place (id) ON DELETE CASCADE,
  division_code VARCHAR2(7 CHAR) NOT NULL CONSTRAINT place_area_division_fk REFERENCES division (code),
  CONSTRAINT place_area_pk PRIMARY KEY (place_id, division_code)
);
CREATE INDEX place_area_division_ix ON place_area (division_code);

-- The owner, the spot and the areas can never be changed. Otherwise a rounded spot could be used to work out the area again.
GRANT SELECT, INSERT, DELETE, UPDATE (name, reach_km) ON place TO warnings_app;
GRANT SELECT, INSERT ON place_area TO warnings_app;
