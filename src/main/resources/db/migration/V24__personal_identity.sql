ALTER TABLE community_profiles
    ADD COLUMN username varchar(30) CHECK (username ~ '^[a-z0-9_]{3,30}$'),
    ADD COLUMN avatar varchar(12) NOT NULL DEFAULT 'OLIVE' CHECK (avatar IN ('OLIVE','GOLD','CLAY')),
    ADD COLUMN cover varchar(12) NOT NULL DEFAULT 'GROVE' CHECK (cover IN ('GROVE','IVORY','TATREEZ')),
    ADD COLUMN preferred_language varchar(2) CHECK (preferred_language IN ('ar','en')),
    ADD COLUMN website varchar(300),
    ADD COLUMN roots_description varchar(500),
    ADD COLUMN public_profile boolean NOT NULL DEFAULT false,
    ADD COLUMN public_membership boolean NOT NULL DEFAULT false;

CREATE UNIQUE INDEX community_profiles_username_unique ON community_profiles(username) WHERE username IS NOT NULL;

CREATE TABLE community_heritage_connections (
    user_id bigint REFERENCES community_profiles(user_id) ON DELETE CASCADE,
    village_id bigint REFERENCES villages(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id,village_id)
);
CREATE INDEX community_heritage_connections_village ON community_heritage_connections(village_id);
CREATE INDEX community_posts_author_memories ON community_posts(author_id,created_at DESC,id DESC)
    WHERE NOT hidden AND kind='MEMORY';

ALTER TABLE community_ambassadors
    ADD COLUMN approved_by bigint REFERENCES app_users(id) ON DELETE RESTRICT,
    ADD COLUMN approved_at timestamptz,
    ADD CHECK ((approved_by IS NULL) = (approved_at IS NULL)),
    ADD CHECK (approved_by IS NULL OR approved_by <> user_id);
