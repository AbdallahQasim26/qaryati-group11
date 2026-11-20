-- Range scans for the dashboard's UTC submission and review windows.
CREATE INDEX idx_edit_requests_created_at ON edit_requests (created_at);
CREATE INDEX idx_edit_reviews_reviewed_at ON edit_reviews (reviewed_at) INCLUDE (decision);
