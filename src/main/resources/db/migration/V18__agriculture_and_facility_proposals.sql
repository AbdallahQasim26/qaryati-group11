-- Version Author: AliFoq
-- Migration V18: Support typed agriculture and public facility contribution proposals

ALTER TABLE edit_requests DROP CONSTRAINT IF EXISTS edit_requests_category_check;
ALTER TABLE edit_requests ADD CONSTRAINT edit_requests_category_check
    CHECK (category IN ('VILLAGE','POPULATION','HISTORY','LANDMARK','ALTERNATIVE_NAME','AGRICULTURE','FACILITY'));

ALTER TABLE contribution_publications DROP CONSTRAINT IF EXISTS contribution_publications_category_check;
ALTER TABLE contribution_publications ADD CONSTRAINT contribution_publications_category_check
    CHECK (category IN ('VILLAGE','POPULATION','HISTORY','LANDMARK','ALTERNATIVE_NAME','AGRICULTURE','FACILITY'));

CREATE TABLE edit_agriculture_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_agriculture(id),
    item_name VARCHAR(150) NOT NULL CHECK (length(btrim(item_name)) > 0),
    description TEXT
);

CREATE TABLE edit_facility_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_facilities(id),
    facility_name VARCHAR(180) NOT NULL CHECK (length(btrim(facility_name)) > 0),
    facility_type VARCHAR(90) NOT NULL CHECK (length(btrim(facility_type)) > 0),
    description TEXT
);

CREATE INDEX idx_agriculture_proposal_target ON edit_agriculture_proposals(target_id);
CREATE INDEX idx_facility_proposal_target ON edit_facility_proposals(target_id);
