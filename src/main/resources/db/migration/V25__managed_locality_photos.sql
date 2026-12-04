CREATE TABLE locality_photo_assets (
    asset_key char(64) PRIMARY KEY CHECK (asset_key ~ '^[a-f0-9]{64}$'),
    full_jpeg bytea NOT NULL CHECK (octet_length(full_jpeg) BETWEEN 4 AND 1048576),
    thumbnail_jpeg bytea NOT NULL CHECK (octet_length(thumbnail_jpeg) BETWEEN 4 AND 131072),
    byte_count integer GENERATED ALWAYS AS (octet_length(full_jpeg) + octet_length(thumbnail_jpeg)) STORED,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE locality_photo_submissions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    village_id bigint NOT NULL REFERENCES villages(id),
    asset_key char(64) NOT NULL REFERENCES locality_photo_assets(asset_key),
    contributor_id bigint NOT NULL REFERENCES app_users(id),
    reviewer_id bigint REFERENCES app_users(id),
    supersedes uuid REFERENCES locality_photo_submissions(id),
    legacy_supersedes bigint REFERENCES village_photos(id),
    status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','ARCHIVED','WITHDRAWN')),
    metadata jsonb NOT NULL CHECK (jsonb_typeof(metadata) = 'object'),
    geographic_verified boolean NOT NULL DEFAULT false,
    cover_eligible boolean NOT NULL DEFAULT false,
    display_order integer NOT NULL DEFAULT 100 CHECK (display_order BETWEEN 0 AND 999),
    created_at timestamptz NOT NULL DEFAULT now(),
    reviewed_at timestamptz,
    CHECK (num_nonnulls(supersedes,legacy_supersedes) <= 1),
    CHECK (reviewer_id IS DISTINCT FROM contributor_id),
    CHECK ((status IN ('APPROVED','ARCHIVED','REJECTED')) = (reviewer_id IS NOT NULL AND reviewed_at IS NOT NULL)),
    CHECK (NOT cover_eligible OR (geographic_verified AND status IN ('APPROVED','ARCHIVED')
        AND metadata->>'context' IN ('MODERN_LOCALITY','PRE_2023_GAZA','PRE_DEPOPULATION','SURVIVING_SITE')))
);
CREATE INDEX locality_photo_gallery ON locality_photo_submissions (village_id, display_order, id) WHERE status = 'APPROVED';
CREATE INDEX locality_photo_moderation ON locality_photo_submissions (status, created_at DESC, id);
CREATE INDEX locality_photo_owner ON locality_photo_submissions (contributor_id, created_at DESC);
CREATE UNIQUE INDEX locality_photo_active_original ON locality_photo_submissions (village_id, asset_key)
    WHERE status = 'APPROVED';
CREATE UNIQUE INDEX locality_photo_pending_original ON locality_photo_submissions (village_id, asset_key)
    WHERE status = 'PENDING';
CREATE UNIQUE INDEX locality_photo_pending_correction ON locality_photo_submissions (supersedes) WHERE status = 'PENDING';
CREATE UNIQUE INDEX locality_photo_pending_legacy_correction ON locality_photo_submissions (legacy_supersedes) WHERE status = 'PENDING';

CREATE TABLE locality_photo_legacy_settings (
    photo_id bigint PRIMARY KEY REFERENCES village_photos(id) ON DELETE CASCADE,
    archived boolean NOT NULL DEFAULT false,
    cover_disabled boolean NOT NULL DEFAULT false,
    display_order integer CHECK (display_order BETWEEN 0 AND 999)
);

CREATE TABLE locality_photo_covers (
    village_id bigint PRIMARY KEY REFERENCES villages(id) ON DELETE CASCADE,
    managed_id uuid UNIQUE REFERENCES locality_photo_submissions(id),
    legacy_id bigint UNIQUE REFERENCES village_photos(id) ON DELETE CASCADE,
    CHECK (num_nonnulls(managed_id,legacy_id) = 1)
);

CREATE TABLE locality_photo_history (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    managed_id uuid REFERENCES locality_photo_submissions(id),
    legacy_id bigint REFERENCES village_photos(id) ON DELETE SET NULL,
    actor_id bigint NOT NULL REFERENCES app_users(id),
    action varchar(24) NOT NULL,
    reason varchar(500),
    occurred_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX locality_photo_history_submission ON locality_photo_history (managed_id, id DESC);
