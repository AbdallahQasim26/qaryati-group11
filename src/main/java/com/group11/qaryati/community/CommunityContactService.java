package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.group11.qaryati.community.CommunityStore.*;

@Service
public class CommunityContactService {
    private final CommunityStore db;

    CommunityContactService(CommunityStore db) {
        this.db=db;
    }

    private record Pair(long sender, long recipient, long village) {
        long other(long user) {
            return sender == user ? recipient : sender;
        }
    }

    private Pair pair(long user,UUID id) {
        var row=db.one("""
            SELECT requester_id,recipient_id,village_id FROM community_contacts
            WHERE id=? AND ? IN (requester_id,recipient_id)
            """,id,user);
        return new Pair((long)row.get("requester_id"),(long)row.get("recipient_id"),(long)row.get("village_id"));
    }

    private void unblocked(long first,long second) {
        if (!db.sql.queryForList("""
            SELECT 1 FROM community_blocks WHERE (blocker_id=? AND blocked_id=?) OR (blocker_id=? AND blocked_id=?)
            """,first,second,second,first).isEmpty()) throw missing();
    }

    private void eligible(long recipient,long village) {
        db.one("""
            SELECT 1 FROM community_profiles p JOIN community_ambassadors a USING(user_id)
            WHERE p.user_id=? AND a.village_id=? AND p.volunteer AND p.allow_contact AND a.available
            """,recipient,village);
    }

    @Transactional
    public UUID request(long user,CommunityInput.Contact input) {
        long recipient=(long)db.one("SELECT user_id FROM community_profiles WHERE public_id=?",input.recipient()).get("user_id");
        if(user==recipient) throw missing();
        db.lockPair(user,recipient);
        unblocked(user,recipient);
        eligible(recipient,input.villageId());
        db.rate(user,"contacts",5);
        db.ensureProfile(user);
        db.sql.update("""
            UPDATE community_contacts SET status='EXPIRED',decided_at=now()
            WHERE least(requester_id,recipient_id)=? AND greatest(requester_id,recipient_id)=?
            AND status='PENDING' AND expires_at<=now()
            """,Math.min(user,recipient),Math.max(user,recipient));
        if(!db.sql.queryForList("""
            SELECT c.id FROM community_contacts c LEFT JOIN community_conversations v ON v.id=c.id
            WHERE least(c.requester_id,c.recipient_id)=? AND greatest(c.requester_id,c.recipient_id)=?
            AND (c.status='PENDING' OR (v.id IS NOT NULL AND v.ended_at IS NULL)
                OR (c.status='DECLINED' AND c.decided_at>now()-interval '7 days'))
            LIMIT 1
            """,Math.min(user,recipient),Math.max(user,recipient)).isEmpty()) throw conflict("Contact unavailable");
        UUID id=db.id("""
            INSERT INTO community_contacts(requester_id,recipient_id,village_id,topic,introduction)
            VALUES (?,?,?,?,?) RETURNING id
            """,user,recipient,input.villageId(),input.topic(),input.introduction());
        db.notify(recipient,"CONTACT");
        return id;
    }

    public List<Map<String,Object>> contacts(long user,int page,int size) {
        return db.page("""
            SELECT c.id,c.village_id,c.topic,c.introduction,c.created_at,c.expires_at,
                CASE WHEN c.status='PENDING' AND c.expires_at<=now() THEN 'EXPIRED' ELSE c.status END AS status,
                c.requester_id=CAST(? AS bigint) AS outgoing,u.display_name,p.public_id
            FROM community_contacts c JOIN app_users u ON u.id=CASE WHEN c.requester_id=? THEN c.recipient_id ELSE c.requester_id END
            JOIN community_profiles p ON p.user_id=u.id
            WHERE ? IN (c.requester_id,c.recipient_id) ORDER BY c.created_at DESC,c.id DESC
            """,page,size,user,user,user);
    }

    @Transactional
    public void decide(long user,UUID id,CommunityInput.ContactDecision decision) {
        Pair pair=pair(user,id);
        boolean cancel=decision==CommunityInput.ContactDecision.CANCELLED;
        if(user!=(cancel?pair.sender():pair.recipient())) throw missing();
        db.lockPair(pair.sender(),pair.recipient());
        if(decision==CommunityInput.ContactDecision.ACCEPTED) {
            unblocked(pair.sender(),pair.recipient());
            if (!db.sql.queryForList("SELECT id FROM community_conversations WHERE id=?",id).isEmpty()) return;
            eligible(pair.recipient(),pair.village());
        }
        if(db.sql.update("""
            UPDATE community_contacts SET status=?,decided_at=now()
            WHERE id=? AND status='PENDING' AND expires_at>now()
            """,decision.name(),id)!=1) throw conflict("Contact is no longer pending");
        if(decision==CommunityInput.ContactDecision.ACCEPTED) {
            db.sql.update("INSERT INTO community_conversations(id) VALUES (?)",id);
            db.notify(pair.sender(),"ACCEPTED");
        }
    }

    public List<Map<String,Object>> conversations(long user,int page,int size) {
        return db.page("""
            SELECT v.id,v.ended_at,c.village_id,u.display_name,p.public_id,
                (SELECT count(*) FROM community_messages m
                 WHERE m.conversation_id=v.id AND m.sender_id<>? AND m.read_at IS NULL) AS unread
            FROM community_conversations v JOIN community_contacts c ON c.id=v.id
            JOIN app_users u ON u.id=CASE WHEN c.requester_id=? THEN c.recipient_id ELSE c.requester_id END
            JOIN community_profiles p ON p.user_id=u.id WHERE ? IN (c.requester_id,c.recipient_id)
            ORDER BY c.decided_at DESC,c.id DESC
            """,page,size,user,user,user);
    }

    public Map<String,Object> unread(long user) {
        return db.one("""
            SELECT (SELECT count(*) FROM community_notifications n WHERE n.user_id=? AND n.read_at IS NULL) AS notifications,
                   (SELECT count(*) FROM community_messages m JOIN community_contacts c ON c.id=m.conversation_id
                    WHERE ? IN (c.requester_id,c.recipient_id) AND m.sender_id<>? AND m.read_at IS NULL)
                   + (SELECT count(*) FROM community_contacts c WHERE c.recipient_id=?
                          AND c.status='PENDING' AND c.expires_at>now()) AS messages
            """,user,user,user,user);
    }

    private void requireConversation(UUID id) {
        db.one("SELECT id FROM community_conversations WHERE id=?",id);
    }

    public List<Map<String,Object>> history(long user,UUID id,int page,int size) {
        pair(user,id);
        requireConversation(id);
        return db.page("""
            SELECT id,body,created_at,sender_id=CAST(? AS bigint) AS sent_by_me
            FROM community_messages WHERE conversation_id=? ORDER BY created_at DESC,id DESC
            """,page,size,user,id);
    }

    @Transactional
    public void read(long user,UUID id) {
        pair(user,id);
        requireConversation(id);
        db.sql.update("UPDATE community_messages SET read_at=now() WHERE conversation_id=? AND sender_id<>? AND read_at IS NULL",id,user);
    }

    @Transactional
    public UUID send(long user,UUID id,String message) {
        Pair pair=pair(user,id);
        db.lockPair(pair.sender(),pair.recipient());
        unblocked(pair.sender(),pair.recipient());
        eligible(pair.recipient(),pair.village());
        db.one("SELECT id FROM community_conversations WHERE id=? AND ended_at IS NULL",id);
        db.rate(user,"messages",60);
        UUID messageId=db.id("INSERT INTO community_messages(conversation_id,sender_id,body) VALUES (?,?,?) RETURNING id",id,user,message);
        db.notify(pair.other(user),"MESSAGE");
        return messageId;
    }

    @Transactional
    public void end(long user,UUID id) {
        Pair pair=pair(user,id);
        db.active(user);
        requireConversation(id);
        db.sql.update("UPDATE community_conversations SET ended_at=now() WHERE id=? AND ended_at IS NULL",id);
    }

    public List<Map<String,Object>> blocks(long user,int page,int size) {
        return db.page("""
            SELECT u.display_name,p.public_id FROM community_blocks b JOIN app_users u ON u.id=b.blocked_id
            JOIN community_profiles p ON p.user_id=u.id WHERE b.blocker_id=? ORDER BY p.public_id
            """,page,size,user);
    }

    @Transactional
    public void block(long user,UUID publicId,boolean add) {
        long other=(long)db.one("SELECT user_id FROM community_profiles WHERE public_id=?",publicId).get("user_id");
        if(user==other) throw missing();
        db.sql.queryForList("SELECT id FROM app_users WHERE id IN (?,?) ORDER BY id FOR UPDATE",user,other);
        db.active(user);
        if(!add) {
            db.sql.update("DELETE FROM community_blocks WHERE blocker_id=? AND blocked_id=?",user,other);
            return;
        }
        db.sql.update("INSERT INTO community_blocks VALUES (?,?) ON CONFLICT DO NOTHING",user,other);
        db.sql.update("""
            UPDATE community_contacts SET status='CANCELLED',decided_at=now() WHERE status='PENDING'
            AND least(requester_id,recipient_id)=? AND greatest(requester_id,recipient_id)=?
            """,Math.min(user,other),Math.max(user,other));
        db.sql.update("""
            UPDATE community_conversations v SET ended_at=now() FROM community_contacts c
            WHERE v.id=c.id AND v.ended_at IS NULL AND least(c.requester_id,c.recipient_id)=?
            AND greatest(c.requester_id,c.recipient_id)=?
            """,Math.min(user,other),Math.max(user,other));
    }

    public Map<String,Object> notifications(long user,int page,int size) {
        return Map.of("unread",db.sql.queryForObject("SELECT count(*) FROM community_notifications WHERE user_id=? AND read_at IS NULL",Long.class,user),
            "items",db.page("""
                SELECT id,kind,created_at,read_at FROM community_notifications WHERE user_id=?
                ORDER BY created_at DESC,id DESC
                """,page,size,user));
    }

    @Transactional
    public void readNotifications(long user,UUID id) {
        db.active(user);
        db.sql.update("""
            UPDATE community_notifications SET read_at=now() WHERE user_id=? AND read_at IS NULL
                  AND (CAST(? AS uuid) IS NULL OR id=?)
            """,user,id,id);
    }
}

