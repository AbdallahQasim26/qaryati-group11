package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.common.exception.ValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.group11.qaryati.community.CommunityStore.*;

@Service
public class CommunityService {
    private final CommunityStore db;

    CommunityService(CommunityStore db) {
        this.db = db;
    }

    public List<Map<String,Object>> discover(String name, Long viewer, boolean joined, int page, int size, String region) {
        if (name.length() > 180) throw new ValidationException("Community search is too long");
        if (!java.util.Set.of("","WEST_BANK","GAZA_STRIP","PALESTINE_1948").contains(region))
            throw new ValidationException("Unknown geographic region");
        return db.page("""
            WITH query AS (SELECT '%' || replace(replace(replace(qaryati_search_normalize(?),'!','!!'),'%','!%'),'_','!_')
                                     || '%' AS pattern)
            SELECT v.id, v.name_ar, v.name_en, v.governorate,
              qaryati_geographic_region(v.governorate,l.geographic_region,v.id) AS geographic_region,
              (SELECT count(*) FROM community_memberships m JOIN app_users u ON u.id=m.user_id
               WHERE m.village_id=v.id AND u.active) AS members,
              EXISTS (SELECT 1 FROM community_memberships m WHERE m.village_id=v.id AND m.user_id=?) AS joined
            FROM query q CROSS JOIN villages v LEFT JOIN locality_metadata l ON v.id=l.village_id
            WHERE (qaryati_search_normalize(v.name_ar) LIKE q.pattern ESCAPE '!'
                OR qaryati_search_normalize(v.name_en) LIKE q.pattern ESCAPE '!'
                OR EXISTS(SELECT 1 FROM village_names n WHERE n.village_id=v.id
                          AND qaryati_search_normalize(n.name) LIKE q.pattern ESCAPE '!'))
              AND (?='' OR qaryati_geographic_region(v.governorate,l.geographic_region,v.id)=?)
              AND (NOT ? OR EXISTS (SELECT 1 FROM community_memberships m WHERE m.village_id=v.id AND m.user_id=?))
            ORDER BY joined DESC,v.name_ar,v.id
            """, page,size,name,viewer,region,region,joined,viewer);
    }

    public Map<String,Object> locality(long village, Long viewer) {
        return db.one("""
            SELECT v.id,v.name_ar,v.name_en,v.governorate,
              qaryati_geographic_region(v.governorate,l.geographic_region,v.id) AS geographic_region,
              (SELECT count(*) FROM community_memberships m JOIN app_users u ON u.id=m.user_id
               WHERE m.village_id=v.id AND u.active) AS members,
              EXISTS (SELECT 1 FROM community_memberships m WHERE m.village_id=v.id AND m.user_id=?) AS joined
            FROM villages v LEFT JOIN locality_metadata l ON l.village_id=v.id WHERE v.id=?
            """,viewer,village);
    }

    @Transactional
    public void membership(long user, long village, boolean join) {
        db.active(user);
        if (join) {
            locality(village,user);
            db.sql.update("INSERT INTO community_memberships(village_id,user_id) VALUES (?,?) ON CONFLICT DO NOTHING",village,user);
        } else {
            db.revokeContact(user,village);
            db.sql.update("DELETE FROM community_memberships WHERE village_id=? AND user_id=?",village,user);
        }
    }

    public Map<String,Object> profile(long user) {
        return db.one("""
            SELECT p.origin_id,p.residence_id,p.diaspora,p.bio,p.interests,
              coalesce(p.show_origin,false) AS show_origin,coalesce(p.show_residence,false) AS show_residence,
              coalesce(p.volunteer,false) AS volunteer,coalesce(p.allow_contact,false) AS allow_contact,
              coalesce(p.notifications,false) AS notifications
            FROM app_users u LEFT JOIN community_profiles p ON p.user_id=u.id WHERE u.id=? AND u.active
            """,user);
    }

    @Transactional
    public void profile(long user, CommunityInput.Profile input) {
        db.active(user);
        if (input.residenceId()!=null && input.diaspora()!=null && !input.diaspora().isBlank()) {
            throw new ValidationException("Choose one place of residence");
        }
        if (input.originId()!=null) locality(input.originId(),user);
        if (input.residenceId()!=null) locality(input.residenceId(),user);
        db.ensureProfile(user);
        db.sql.update("""
            UPDATE community_profiles SET origin_id=?,residence_id=?,diaspora=?,bio=?,interests=?,
            show_origin=?,show_residence=?,volunteer=?,allow_contact=?,notifications=? WHERE user_id=?
            """,input.originId(),input.residenceId(),input.residenceId()==null?input.diaspora():null,
            input.bio(),input.interests(),Boolean.TRUE.equals(input.showOrigin()),Boolean.TRUE.equals(input.showResidence()),
            Boolean.TRUE.equals(input.volunteer()),Boolean.TRUE.equals(input.allowContact()),Boolean.TRUE.equals(input.notifications()),user);
        if (!Boolean.TRUE.equals(input.notifications())) db.sql.update("DELETE FROM community_notifications WHERE user_id=?",user);
        if (!Boolean.TRUE.equals(input.volunteer()) || !Boolean.TRUE.equals(input.allowContact())) db.revokeContact(user,null);
    }

    public List<Map<String,Object>> ambassadors(Long village,int page,int size) {
        return db.page("""
            SELECT p.public_id,a.village_id,v.name_ar,v.name_en,u.display_name,a.expertise,a.languages,a.introduction,a.available,
                   (p.allow_contact AND a.available) AS accepts_contact,(a.approved_at IS NOT NULL) AS approved,
                   o.name_ar AS origin_ar,o.name_en AS origin_en,r.name_ar AS residence_ar,r.name_en AS residence_en,
                   (p.show_residence AND p.diaspora IS NOT NULL) AS outside_palestine
            FROM community_ambassadors a JOIN community_profiles p USING(user_id)
            JOIN app_users u ON u.id=a.user_id
            JOIN villages v ON v.id=a.village_id
            LEFT JOIN villages o ON p.show_origin AND o.id=p.origin_id
            LEFT JOIN villages r ON p.show_residence AND r.id=p.residence_id
            WHERE (CAST(? AS bigint) IS NULL OR a.village_id=?) AND p.volunteer AND u.active
            ORDER BY u.display_name,p.public_id,a.village_id
            """,page,size,village,village);
    }

    @Transactional
    public void ambassador(long user,long village,CommunityInput.Ambassador input) {
        db.active(user);
        db.requireMember(user,village);
        db.ensureProfile(user);
        db.sql.update("""
            INSERT INTO community_ambassadors(village_id,user_id,expertise,languages,introduction,available)
            VALUES (?,?,?,?,?,?) ON CONFLICT (village_id,user_id) DO UPDATE SET expertise=excluded.expertise,
              languages=excluded.languages,introduction=excluded.introduction,available=excluded.available
              ,approved_by=CASE WHEN (community_ambassadors.expertise,community_ambassadors.languages,community_ambassadors.introduction)
                              IS DISTINCT FROM (excluded.expertise,excluded.languages,excluded.introduction) THEN NULL ELSE community_ambassadors.approved_by END
              ,approved_at=CASE WHEN (community_ambassadors.expertise,community_ambassadors.languages,community_ambassadors.introduction)
                              IS DISTINCT FROM (excluded.expertise,excluded.languages,excluded.introduction) THEN NULL ELSE community_ambassadors.approved_at END
            """,village,user,input.expertise(),input.languages(),input.introduction(),input.available());
        if (!input.available()) db.revokeContact(user,village);
    }

    List<Map<String,Object>> ambassadorReview(int page,int size) {
        return db.page("""
                SELECT p.public_id,a.village_id,v.name_ar,v.name_en,u.display_name,
                       a.expertise,a.languages,a.introduction,(a.approved_at IS NOT NULL) AS approved
                FROM community_ambassadors a JOIN app_users u ON a.user_id=u.id AND u.active
                JOIN community_profiles p ON p.user_id=u.id AND p.volunteer JOIN villages v ON v.id=a.village_id
                ORDER BY a.approved_at NULLS FIRST,v.name_ar,a.user_id
                """,page,size);
    }

    @Transactional
    void approveAmbassador(long admin,long village,UUID profile,boolean approved) {
        var count=db.sql.update("""
                UPDATE community_ambassadors a SET approved_by=CASE WHEN ? THEN ? END,
                    approved_at=CASE WHEN ? THEN now() END
                FROM community_profiles p,app_users u
                WHERE a.user_id=p.user_id AND u.id=a.user_id AND u.active AND p.volunteer
                  AND a.village_id=? AND p.public_id=? AND a.user_id<>?
                """,approved,admin,approved,village,profile,admin);
        if(count!=1) throw missing();
    }

    @Transactional
    public void withdraw(long user,long village) {
        db.active(user);
        db.revokeContact(user,village);
        db.sql.update("DELETE FROM community_ambassadors WHERE village_id=? AND user_id=?",village,user);
    }

    public List<Map<String,Object>> posts(Long village,Long viewer,CommunityInput.Kind kind,int page,int size) {
        return db.page("""
            SELECT p.id,p.village_id,p.kind,p.category,p.title,p.body,p.source,p.created_at,p.updated_at,u.display_name,
                v.name_ar,v.name_en,(p.author_id IS NOT DISTINCT FROM CAST(? AS bigint)) AS owned,
                EXISTS (SELECT 1 FROM community_replies r JOIN app_users a ON a.id=r.author_id
                        WHERE r.post_id=p.id AND r.helpful AND NOT r.hidden AND a.active) AS resolved,
                (SELECT count(*) FROM community_post_reactions x WHERE x.post_id=p.id) AS reactions,
                EXISTS (SELECT 1 FROM community_post_reactions x WHERE x.post_id=p.id AND x.user_id=?) AS reacted
            FROM community_posts p JOIN app_users u ON u.id=p.author_id JOIN villages v ON v.id=p.village_id
            WHERE NOT p.hidden AND u.active AND (CAST(? AS bigint) IS NULL OR p.village_id=?)
              AND (CAST(? AS varchar) IS NULL OR p.kind=?)
            ORDER BY p.created_at DESC,p.id DESC
            """,page,size,viewer,viewer,village,village,kind==null?null:kind.name(),kind==null?null:kind.name());
    }

    Map<String,Object> visiblePost(UUID post) {
        return db.one("""
            SELECT p.id,p.author_id,p.village_id,p.kind FROM community_posts p JOIN app_users a ON a.id=p.author_id
            WHERE p.id=? AND NOT p.hidden AND a.active FOR UPDATE OF p
            """,post);
    }

    @Transactional
    public UUID post(long user,long village,CommunityInput.Post input) {
        db.active(user);
        db.requireMember(user,village);
        db.rate(user,"content",30);
        return db.id("""
            INSERT INTO community_posts(village_id,author_id,kind,category,title,body,source)
            VALUES (?,?,?,?,?,?,?) RETURNING id
            """,village,user,input.kind().name(),input.category().name(),input.title(),input.body(),input.source());
    }

    @Transactional
    public void editPost(long user,UUID post,CommunityInput.Post input) {
        db.active(user);
        db.rate(user,"content",30);
        if (db.sql.update("""
            UPDATE community_posts SET title=?,body=?,category=?,source=?,updated_at=now()
            WHERE id=? AND author_id=? AND NOT hidden AND kind=?
            """,input.title(),input.body(),input.category().name(),input.source(),post,user,input.kind().name())!=1) throw missing();
    }

    @Transactional
    public void deletePost(long user,UUID post) {
        db.active(user);
        if(db.sql.update("UPDATE community_posts SET hidden=true WHERE id=? AND author_id=? AND NOT hidden",post,user)!=1) throw missing();
    }

    public List<Map<String,Object>> replies(UUID post,Long viewer,int page,int size) {
        return db.page("""
            SELECT r.id,r.body,r.helpful,r.created_at,r.updated_at,u.display_name,
                   (r.author_id IS NOT DISTINCT FROM CAST(? AS bigint)) AS owned,
                   (SELECT count(*) FROM community_reply_reactions x WHERE x.reply_id=r.id) AS reactions,
                   EXISTS (SELECT 1 FROM community_reply_reactions x WHERE x.reply_id=r.id AND x.user_id=?) AS reacted
            FROM community_replies r JOIN community_posts p ON p.id=r.post_id
            JOIN app_users u ON u.id=r.author_id JOIN app_users a ON a.id=p.author_id
            WHERE p.id=? AND NOT p.hidden AND NOT r.hidden AND u.active AND a.active
            ORDER BY r.helpful DESC,r.created_at,r.id
            """,page,size,viewer,viewer,post);
    }

    @Transactional
    public UUID reply(long user,UUID post,String body) {
        db.active(user);
        var parent=visiblePost(post);
        db.requireMember(user,(long)parent.get("village_id"));
        db.rate(user,"content",30);
        UUID id=db.id("INSERT INTO community_replies(post_id,author_id,body) VALUES (?,?,?) RETURNING id",post,user,body);
        long author=(long)parent.get("author_id");
        if(author!=user) db.notify(author,parent.get("kind").equals("QUESTION")?"ANSWER":"REPLY");
        return id;
    }

    @Transactional
    public void editReply(long user,UUID post,UUID reply,String body) {
        db.active(user);
        visiblePost(post);
        db.rate(user,"content",30);
        if(db.sql.update("UPDATE community_replies SET body=?,updated_at=now(),helpful=false WHERE id=? AND post_id=? AND author_id=? AND NOT hidden",body,reply,post,user)!=1) throw missing();
    }

    @Transactional
    public void deleteReply(long user,UUID post,UUID reply) {
        db.active(user);
        visiblePost(post);
        if(db.sql.update("UPDATE community_replies SET hidden=true,helpful=false WHERE id=? AND post_id=? AND author_id=? AND NOT hidden",reply,post,user)!=1) throw missing();
    }

    @Transactional
    public void helpful(long user,UUID post,UUID reply,boolean choose) {
        db.active(user);
        var parent=visiblePost(post);
        if((long)parent.get("author_id")!=user || !parent.get("kind").equals("QUESTION")) throw missing();
        if (choose) {
            db.one("SELECT r.id FROM community_replies r JOIN app_users u ON u.id=r.author_id WHERE r.id=? AND r.post_id=? AND NOT r.hidden AND u.active AND r.author_id<>?",reply,post,user);
            db.sql.update("UPDATE community_replies SET helpful=false WHERE post_id=? AND helpful",post);
        }
        db.sql.update("UPDATE community_replies SET helpful=? WHERE post_id=? AND id=? AND NOT hidden",choose,post,reply);
    }

    @Transactional
    public void reaction(long user,UUID post,UUID reply,boolean add) {
        db.active(user);
        var parent=visiblePost(post);
        db.requireMember(user,(long)parent.get("village_id"));
        if (reply==null) {
            if (add) db.sql.update("INSERT INTO community_post_reactions VALUES (?,?) ON CONFLICT DO NOTHING",post,user);
            else db.sql.update("DELETE FROM community_post_reactions WHERE post_id=? AND user_id=?",post,user);
        } else {
            db.one("SELECT r.id FROM community_replies r JOIN app_users u ON u.id=r.author_id WHERE r.id=? AND r.post_id=? AND NOT r.hidden AND u.active",reply,post);
            if (add) db.sql.update("INSERT INTO community_reply_reactions VALUES (?,?) ON CONFLICT DO NOTHING",reply,user);
            else db.sql.update("DELETE FROM community_reply_reactions WHERE reply_id=? AND user_id=?",reply,user);
        }
    }
}

