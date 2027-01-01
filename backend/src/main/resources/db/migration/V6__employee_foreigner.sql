-- Add the personnel profile flag for foreign nationals.
ALTER TABLE employee ADD COLUMN foreigner BOOLEAN NOT NULL DEFAULT FALSE;
