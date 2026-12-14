-- Language and region of the fake data a project generates. Changing it does not rewrite records;
-- it applies to the ones generated afterwards.
ALTER TABLE projects ADD COLUMN data_locale VARCHAR(10) DEFAULT 'ES_MX' NOT NULL;
ALTER TABLE projects ADD CONSTRAINT ck_projects_data_locale
    CHECK (data_locale IN ('ES_MX', 'ES_ES', 'EN_US', 'EN_GB', 'PT_BR', 'FR_FR', 'DE_DE', 'IT_IT'));
