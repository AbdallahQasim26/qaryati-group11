CREATE TABLE community_profiles (
    user_id bigint PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
    public_id uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    origin_id bigint REFERENCES villages(id) ON DELETE SET NULL,
    residence_id bigint REFERENCES villages(id) ON DELETE SET NULL,
    diaspora varchar(100),
    bio varchar(500),
    interests varchar(200),
    show_origin boolean NOT NULL DEFAULT false,
    show_residence boolean NOT NULL DEFAULT false,
    volunteer boolean NOT NULL DEFAULT false,
    allow_contact boolean NOT NULL DEFAULT false,
    notifications boolean NOT NULL DEFAULT false,
    CHECK (residence_id IS NULL OR diaspora IS NULL)
);

CREATE TABLE community_memberships (
    village_id bigint REFERENCES villages(id) ON DELETE CASCADE,
    user_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    joined_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (village_id,user_id)
);
CREATE INDEX community_memberships_user ON community_memberships(user_id,village_id);

CREATE TABLE community_ambassadors (
    village_id bigint NOT NULL,
    user_id bigint NOT NULL,
    expertise varchar(200) NOT NULL,
    languages varchar(100) NOT NULL,
    introduction varchar(500) NOT NULL,
    available boolean NOT NULL DEFAULT true,
    PRIMARY KEY (village_id,user_id),
    FOREIGN KEY (village_id,user_id) REFERENCES community_memberships(village_id,user_id) ON DELETE CASCADE
);

CREATE TABLE community_posts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    village_id bigint NOT NULL REFERENCES villages(id) ON DELETE CASCADE,
    author_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    kind varchar(10) NOT NULL CHECK (kind IN ('MEMORY','QUESTION')),
    category varchar(20) NOT NULL CHECK (category IN ('HISTORY','TRADITIONS','HERITAGE','AGRICULTURE','PHOTOGRAPHS','LANDMARKS','ORAL_HISTORY','OTHER')),
    title varchar(160) NOT NULL CHECK (length(btrim(title)) > 0),
    body varchar(6000) NOT NULL CHECK (length(btrim(body)) > 0),
    source varchar(500),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    hidden boolean NOT NULL DEFAULT false
);
CREATE INDEX community_posts_feed ON community_posts(village_id, created_at DESC,id DESC) WHERE NOT hidden;
CREATE INDEX community_posts_recent ON community_posts(created_at DESC,id DESC) WHERE NOT hidden;

CREATE TABLE community_replies (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id uuid NOT NULL REFERENCES community_posts(id) ON DELETE CASCADE,
    author_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    body varchar(3000) NOT NULL CHECK (length(btrim(body)) > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    helpful boolean NOT NULL DEFAULT false,
    hidden boolean NOT NULL DEFAULT false
);
CREATE INDEX community_replies_post ON community_replies(post_id,created_at,id);
CREATE UNIQUE INDEX community_replies_one_helpful ON community_replies(post_id) WHERE helpful;

CREATE TABLE community_post_reactions (
    post_id uuid REFERENCES community_posts(id) ON DELETE CASCADE,
    user_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (post_id,user_id)
);
CREATE TABLE community_reply_reactions (
    reply_id uuid REFERENCES community_replies(id) ON DELETE CASCADE,
    user_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (reply_id,user_id)
);

CREATE TABLE community_blocks (
    blocker_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    blocked_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (blocker_id,blocked_id),
    CHECK (blocker_id <> blocked_id)
);

CREATE TABLE community_contacts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    requester_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    recipient_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    village_id bigint NOT NULL REFERENCES villages(id) ON DELETE CASCADE,
    topic varchar(160) NOT NULL,
    introduction varchar(500) NOT NULL,
    status varchar(12) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','ACCEPTED','DECLINED','CANCELLED','EXPIRED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    decided_at timestamptz,
    expires_at timestamptz NOT NULL DEFAULT (now() + interval '7 days'),
    CHECK (requester_id <> recipient_id)
);
CREATE UNIQUE INDEX community_contacts_pending ON community_contacts
    (least(requester_id,recipient_id),greatest(requester_id,recipient_id)) WHERE status = 'PENDING';
CREATE INDEX community_contacts_requester ON community_contacts(requester_id,created_at DESC,id DESC);
CREATE INDEX community_contacts_recipient ON community_contacts(recipient_id,created_at DESC,id DESC);

CREATE TABLE community_conversations (
    id uuid PRIMARY KEY REFERENCES community_contacts(id) ON DELETE CASCADE,
    ended_at timestamptz
);

CREATE TABLE community_messages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id uuid NOT NULL REFERENCES community_conversations(id) ON DELETE CASCADE,
    sender_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    body varchar(2000) NOT NULL CHECK (length(btrim(body)) > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz
);
CREATE INDEX community_messages_history ON community_messages(conversation_id,created_at DESC,id DESC);
CREATE INDEX community_messages_unread ON community_messages(conversation_id,sender_id) WHERE read_at IS NULL;

CREATE TABLE community_notifications (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id bigint NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    kind varchar(20) NOT NULL CHECK (kind IN ('ANSWER','REPLY','CONTACT','ACCEPTED','MESSAGE','MODERATION')),
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz
);
CREATE INDEX community_notifications_user ON community_notifications(user_id,created_at DESC,id DESC);
CREATE INDEX community_notifications_unread ON community_notifications(user_id) WHERE read_at IS NULL;

CREATE TABLE community_reports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_id bigint NOT NULL REFERENCES app_users(id),
    kind varchar(12) NOT NULL CHECK (kind IN ('POST','REPLY','CONTACT','MESSAGE')),
    target uuid NOT NULL,
    reason varchar(20) NOT NULL CHECK (reason IN ('SPAM','HARASSMENT','INAPPROPRIATE','PRIVACY','MISLEADING','OTHER')),
    decision varchar(12) CHECK (decision IN ('DISMISSED','REVIEWED','HIDDEN')),
    decision_reason varchar(500),
    moderator_id bigint REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    decided_at timestamptz,
    UNIQUE (reporter_id,kind,target)
);
CREATE INDEX community_reports_queue ON community_reports(created_at DESC,id DESC) WHERE decision IS NULL;

CREATE TABLE community_write_limits (
    user_id bigint REFERENCES app_users(id) ON DELETE CASCADE,
    action varchar(20) NOT NULL,
    window_start timestamptz NOT NULL,
    attempts integer NOT NULL CHECK (attempts > 0),
    PRIMARY KEY (user_id,action)
);


CREATE TABLE community_report_access (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_id uuid NOT NULL REFERENCES community_reports(id),
    admin_id bigint NOT NULL REFERENCES app_users(id),
    accessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE community_documentation (
    request_id bigint PRIMARY KEY REFERENCES edit_requests(id),
    kind varchar(5) NOT NULL CHECK (kind IN ('POST','REPLY')),
    target uuid NOT NULL
);
CREATE INDEX community_documentation_source ON community_documentation(kind,target);
