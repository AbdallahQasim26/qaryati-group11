package com.group11.qaryati.community;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.common.exception.ConflictException;
import com.group11.qaryati.common.exception.ValidationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class IdentityService {
    private final CommunityStore db;
    IdentityService(CommunityStore db) { this.db=db; }

    Map<String,Object> own(long user) {
        var profile = new LinkedHashMap<>(db.one("""
                SELECT u.display_name,p.public_id,p.username,p.website,p.roots_description,p.bio,p.interests,
                       coalesce(p.avatar,'OLIVE') AS avatar,coalesce(p.cover,'GROVE') AS cover,p.preferred_language,
                       coalesce(p.public_profile,false) AS public_profile,coalesce(p.public_membership,false) AS public_membership,
                       (SELECT count(*) FROM auth_sessions s WHERE s.user_id=u.id AND s.expires_at>now()) AS sessions,
                       EXISTS (SELECT 1 FROM edit_requests e JOIN edit_reviews r ON r.request_id=e.id
                               WHERE e.editor_id=u.id AND e.status='APPROVED' AND r.decision='APPROVED'
                                 AND r.reviewer_id<>u.id) AS first_approved
                FROM app_users u LEFT JOIN community_profiles p ON p.user_id=u.id WHERE u.id=? AND u.active
                """,user));
        profile.put("connections",db.sql.queryForList("""
                SELECT v.id,v.name_ar,v.name_en FROM community_heritage_connections h
                JOIN villages v ON v.id=h.village_id WHERE h.user_id=? ORDER BY v.name_ar,v.id
                """,user));
        return profile;
    }

    @Transactional
    void update(long user, IdentityController.IdentityInput input) {
        String website=input.safeWebsite();
        db.active(user);
        db.rate(user,"identity",30);
        db.ensureProfile(user);
        var connections=input.connections().stream().distinct().toList();
        for (long id : connections) {
            if (!Boolean.TRUE.equals(db.sql.queryForObject("SELECT EXISTS(SELECT 1 FROM villages WHERE id=?)",Boolean.class,id)))
                throw new ValidationException("Unknown locality");
        }
        try {
            db.sql.update("""
                    UPDATE community_profiles SET username=?,avatar=?,cover=?,preferred_language=?,website=?,
                        roots_description=?,public_profile=?,public_membership=? WHERE user_id=?
                    """,input.username(),input.avatar(),input.cover(),input.preferredLanguage(),website,
                    input.rootsDescription(),Boolean.TRUE.equals(input.publicProfile()),Boolean.TRUE.equals(input.publicMembership()),user);
        } catch (DuplicateKeyException duplicate) {
            throw new ConflictException("Username already in use");
        }
        db.sql.update("UPDATE app_users SET display_name=? WHERE id=?",input.displayName().strip(),user);
        db.sql.update("DELETE FROM community_heritage_connections WHERE user_id=?",user);
        for (long id : connections) {
            db.sql.update("INSERT INTO community_heritage_connections(user_id,village_id) VALUES (?,?)",user,id);
        }
    }

    Map<String,Object> publicProfile(UUID id) {
        return db.one("""
                SELECT p.public_id,u.display_name,p.username,p.website,p.bio,p.interests,p.avatar,p.cover,
                       o.name_ar AS origin_ar,o.name_en AS origin_en,r.name_ar AS residence_ar,r.name_en AS residence_en,
                       CASE WHEN p.show_origin THEN p.roots_description END AS roots_description,
                       (p.show_residence AND p.diaspora IS NOT NULL) AS outside_palestine
                FROM community_profiles p JOIN app_users u ON u.id=p.user_id AND u.active
                LEFT JOIN villages o ON p.show_origin AND o.id=p.origin_id
                LEFT JOIN villages r ON p.show_residence AND r.id=p.residence_id
                WHERE p.public_id=? AND p.public_profile
                """,id);
    }

    List<Map<String,Object>> members(long village,int page,int size) {
        return db.page("""
                SELECT p.public_id,u.display_name,p.username,p.avatar
                FROM community_memberships m JOIN community_profiles p USING(user_id)
                JOIN app_users u ON u.id=m.user_id AND u.active
                WHERE m.village_id=? AND p.public_membership AND p.public_profile
                ORDER BY u.display_name,p.public_id
                """,page,size,village);
    }

    List<Map<String,Object>> memories(long user,int page,int size) {
        return db.page("""
                SELECT p.id,p.village_id,p.title,p.body,p.category,p.created_at,v.name_ar,v.name_en
                FROM community_posts p JOIN villages v ON v.id=p.village_id
                WHERE p.author_id=? AND p.kind='MEMORY' AND NOT p.hidden ORDER BY p.created_at DESC,p.id DESC
                """,page,size,user);
    }
}
