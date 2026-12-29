-- Saved places and browser alerts are gone from the site, and with them what people had saved for them.
-- The line PUSH_APPROVED stays possible in the admin's log: old lines have it.
DROP TABLE delivery;
DROP TABLE alert;
DROP TABLE place_type_off;
DROP TABLE device;
DROP TABLE place_area;
DROP TABLE place;
ALTER TABLE report DROP COLUMN approved_at;
