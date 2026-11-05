-- Additive upgrade: preserve V1-V9, village row shape/IDs, existing requests and hashes.
ALTER TABLE edit_requests DROP CONSTRAINT edit_requests_change_type_check;
ALTER TABLE edit_requests ADD CONSTRAINT edit_requests_change_type_check
    CHECK (change_type IN ('CREATE','UPDATE','DELETE','ADD_FACT','CORRECT_FACT'));
ALTER TABLE edit_requests ADD COLUMN category VARCHAR(20) NOT NULL DEFAULT 'VILLAGE'
    CHECK (category IN ('VILLAGE','POPULATION','HISTORY','LANDMARK','ALTERNATIVE_NAME'));
ALTER TABLE edit_requests ADD COLUMN evidence_source_id BIGINT REFERENCES sources(id);
ALTER TABLE edit_requests ADD COLUMN evidence_note TEXT;
ALTER TABLE edit_requests ADD COLUMN submission_key CHAR(64);
ALTER TABLE edit_requests ADD CONSTRAINT chk_fact_request_evidence CHECK
    (category='VILLAGE' OR (village_id IS NOT NULL AND evidence_source_id IS NOT NULL
      AND evidence_note IS NOT NULL AND length(btrim(evidence_note)) > 0 AND change_type IN ('ADD_FACT','CORRECT_FACT')));
CREATE UNIQUE INDEX idx_edit_pending_submission ON edit_requests(editor_id, submission_key)
    WHERE status='PENDING' AND submission_key IS NOT NULL;
CREATE INDEX idx_edit_pending_id ON edit_requests(id) WHERE status='PENDING';

CREATE TABLE edit_population_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_population(id),
    population_count BIGINT NOT NULL CHECK (population_count >= 0),
    reference_year INTEGER NOT NULL CHECK (reference_year BETWEEN 1800 AND 2200),
    observation_type VARCHAR(15) NOT NULL CHECK (observation_type IN ('CENSUS','ESTIMATE','PROJECTION','UNKNOWN')),
    notes TEXT
);
CREATE TABLE edit_history_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_history_events(id),
    event_year INTEGER CHECK (event_year BETWEEN -10000 AND 2200),
    title VARCHAR(220) NOT NULL CHECK (length(btrim(title)) > 0),
    description TEXT NOT NULL CHECK (length(btrim(description)) > 0)
);
CREATE TABLE edit_landmark_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_landmarks(id),
    name VARCHAR(200) NOT NULL CHECK (length(btrim(name)) > 0),
    category VARCHAR(80) NOT NULL CHECK (length(btrim(category)) > 0),
    description TEXT NOT NULL CHECK (length(btrim(description)) > 0)
);
CREATE TABLE edit_name_proposals (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    target_id BIGINT REFERENCES village_names(id),
    name VARCHAR(180) NOT NULL CHECK (length(btrim(name)) > 0),
    language_code VARCHAR(10) NOT NULL CHECK (language_code IN ('ar','en')),
    name_kind VARCHAR(25) NOT NULL CHECK (name_kind IN ('FORMER','ALTERNATIVE','TRANSLITERATION'))
);

-- Snapshots are intentional audit JSON, not the storage model for published facts.
-- record_id is qualified by category; typed target FKs above protect corrections.
CREATE TABLE contribution_publications (
    request_id BIGINT PRIMARY KEY REFERENCES edit_requests(id) ON DELETE CASCADE,
    village_id BIGINT NOT NULL REFERENCES villages(id),
    category VARCHAR(20) NOT NULL CHECK (category IN ('VILLAGE','POPULATION','HISTORY','LANDMARK','ALTERNATIVE_NAME')),
    record_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL REFERENCES sources(id),
    before_data JSONB,
    after_data JSONB NOT NULL,
    published_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_publications_locality ON contribution_publications(village_id, request_id);
CREATE INDEX idx_population_proposal_target ON edit_population_proposals(target_id);
CREATE INDEX idx_history_proposal_target ON edit_history_proposals(target_id);
CREATE INDEX idx_landmark_proposal_target ON edit_landmark_proposals(target_id);
CREATE INDEX idx_name_proposal_target ON edit_name_proposals(target_id);
