package com.group11.qaryati.auth;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.group11.qaryati.common.ListQuery;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class AdminDashboardService {
    private final JdbcTemplate jdbc;
    private final AdminService admins;
    public AdminDashboardService(JdbcTemplate jdbc,AdminService admins) { this.jdbc=jdbc;this.admins=admins; }

    public AdminDtos.Overview overview(int days) {
        admins.requireAdmin(false);
        if (days < 1 || days > 90) throw AdminService.bad("Invalid days (1-90)");
        var totals=jdbc.queryForMap("""
            SELECT accounts.*, requests.*,
              (SELECT count(*) FROM villages) AS localities,
              (SELECT count(*) FROM edit_reviews) AS decisions
            FROM (SELECT count(*) AS users, count(*) FILTER(WHERE active) AS active_users FROM app_users) accounts
            CROSS JOIN (SELECT count(*) AS contributions, count(*) FILTER(WHERE status='PENDING') AS pending,
              count(*) FILTER(WHERE status='APPROVED') AS approved,
              count(*) FILTER(WHERE status='REJECTED') AS rejected FROM edit_requests) requests
            """);
        return new AdminDtos.Overview(number(totals,"users"),number(totals,"active_users"),number(totals,"localities"),
                number(totals,"pending"),number(totals,"approved"),number(totals,"rejected"),
                jdbc.query(ACTIVITY+" SELECT * FROM activity ORDER BY occurred_at DESC,event_id DESC LIMIT 10",ACTIVITY_MAPPER),
                number(totals,"contributions"),number(totals,"decisions"),
                jdbc.query(DAILY_ACTIVITY,(r,_)->new AdminDtos.DailyActivity(r.getObject("day",java.time.LocalDate.class),
                        r.getLong("submitted"),r.getLong("approved"),r.getLong("rejected")),days));
    }

    private static final String DAILY_ACTIVITY = """
        WITH window_dates AS (
          SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')::date + 1 AS until, CAST(? AS integer) AS days
        ), bounds AS (
          SELECT until-days AS first_day, days,
                 (until-days)::timestamp AT TIME ZONE 'UTC' AS start_time,
                 until::timestamp AT TIME ZONE 'UTC' AS end_time FROM window_dates
        ), submissions AS (
          SELECT (created_at AT TIME ZONE 'UTC')::date AS day, count(*) AS submitted
          FROM edit_requests, bounds WHERE created_at >= start_time AND created_at < end_time GROUP BY 1
        ), decisions AS (
          SELECT (reviewed_at AT TIME ZONE 'UTC')::date AS day,
                 count(*) FILTER (WHERE decision='APPROVED') AS approved,
                 count(*) FILTER (WHERE decision='REJECTED') AS rejected
          FROM edit_reviews, bounds WHERE reviewed_at >= start_time AND reviewed_at < end_time GROUP BY 1
        )
        SELECT day, coalesce(submitted,0) AS submitted, coalesce(approved,0) AS approved,
               coalesce(rejected,0) AS rejected
        FROM (SELECT first_day + n AS day FROM bounds, generate_series(0,days-1) n) calendar
        LEFT JOIN submissions USING(day) LEFT JOIN decisions USING(day) ORDER BY day
        """;
    private long number(java.util.Map<String,Object> values,String key) { return ((Number)values.get(key)).longValue(); }

    public AdminDtos.Page<AdminDtos.Activity> audit(String q,String action,Long actor,String targetType,
            Long targetId,String sort,int page,int size) {
        admins.requireAdmin(false);com.group11.qaryati.common.PageValidation.validatePage(page,size);q=ListQuery.search(q);
        String order = ListQuery.orderBy(sort,Map.of("occurredAt","occurred_at","action","action",
                "targetId","target_id"),"event_id");
        String where=" WHERE true";var args=new ArrayList<Object>();
        if(!q.isEmpty()) {
            where+="""
                 AND (concat_ws(' ',actor_name,reason,target_id::text,event_id,previous_value,new_value) ILIKE ? ESCAPE '!'
                      OR (action='CREDENTIAL_RESET' AND EXISTS (
                          SELECT 1 FROM app_users target WHERE target.id=activity.target_id AND lower(target.email)=lower(?))))
                """;
            args.add(ListQuery.like(q));
            args.add(q);
        }
        if(action!=null && !action.isBlank()) {
            action=action.trim().toUpperCase(Locale.ROOT);
            if(!Set.of("ROLE_CHANGED","ACCOUNT_CHANGED","CREDENTIAL_RESET","SUBMITTED","APPROVED","REJECTED","LOCALITY_IMPORT","SHARED_EXPORT","SHARED_IMPORT").contains(action)) throw AdminService.bad("Invalid audit action");
            where+=" AND action=?";args.add(action);
        }
        if(actor!=null) { if(actor<1)throw AdminService.bad("Invalid actor ID");where+=" AND actor_id=?";args.add(actor); }
        if (targetType!=null && !targetType.isBlank()) {
            String type=targetType.strip().toUpperCase(Locale.ROOT);
            if (!Set.of("USER","CONTRIBUTION","IMPORT_RUN","SHARED_RUN").contains(type)) throw AdminService.bad("Invalid target type");
            where+=" AND target_type=?";args.add(type);
        }
        if (targetId!=null) {
            if (targetId<1) throw AdminService.bad("Invalid target ID");
            where+=" AND target_id=?";args.add(targetId);
        }
        long total=jdbc.queryForObject(ACTIVITY+" SELECT count(*) FROM activity"+where,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        return AdminDtos.Page.of(jdbc.query(ACTIVITY+" SELECT * FROM activity"+where+
                order+" LIMIT ? OFFSET ?",ACTIVITY_MAPPER,args.toArray()),page,size,total);
    }

    public AdminDtos.QualityOverview quality(String issue,String q,int page,int size) {
        admins.requireAdmin(false);com.group11.qaryati.common.PageValidation.validatePage(page,size);q=ListQuery.search(q);
        issue=issue.trim().toUpperCase(Locale.ROOT);
        String condition=switch(issue) {
            case "ALL" -> "(incomplete OR missing_evidence OR unverified_location OR possible_duplicate)";
            case "INCOMPLETE" -> "incomplete"; case "MISSING_EVIDENCE" -> "missing_evidence";
            case "UNVERIFIED_LOCATION" -> "unverified_location";case "POSSIBLE_DUPLICATE" -> "possible_duplicate";
            default -> throw AdminService.bad("Invalid data quality issue");
        };
        var args=new ArrayList<Object>();String search="";
        if(!q.isEmpty()) { search=" AND concat_ws(' ',name_ar,name_en,governorate,historical_district) ILIKE ? ESCAPE '!'";args.add(ListQuery.like(q)); }
        var counts=jdbc.queryForMap(QUALITY+"""
            SELECT count(*) FILTER(WHERE incomplete) AS incomplete,
              count(*) FILTER(WHERE missing_evidence) AS missing,
              count(*) FILTER(WHERE unverified_location) AS unverified,
              count(*) FILTER(WHERE possible_duplicate) AS duplicates,
              count(*) FILTER(WHERE\s""" + condition + """
              ) AS filtered_total
            FROM quality WHERE true
            """+search,args.toArray());
        long total = number(counts, "filtered_total");
        args.add(size);args.add((long)page*size);
        var rows=jdbc.query(QUALITY+" SELECT * FROM quality WHERE "+condition+search+" ORDER BY id LIMIT ? OFFSET ?",
                (r,_)->new AdminDtos.Quality(r.getLong("id"),r.getString("name_ar"),r.getString("governorate"),r.getString("historical_district"),
                    r.getBoolean("incomplete"),r.getBoolean("missing_evidence"),r.getBoolean("unverified_location"),r.getBoolean("possible_duplicate"),
                    r.getString("name_en")),args.toArray());
        return new AdminDtos.QualityOverview(number(counts,"incomplete"),number(counts,"missing"),number(counts,"unverified"),number(counts,"duplicates"),AdminDtos.Page.of(rows,page,size,total));
    }
    private static final RowMapper<AdminDtos.Activity> ACTIVITY_MAPPER=(r,_)->new AdminDtos.Activity(r.getString("event_id"),r.getString("action"),
            r.getObject("actor_id",Long.class),r.getString("actor_name"),r.getString("target_type"),r.getLong("target_id"),r.getString("reason"),
            r.getString("previous_value"),r.getString("new_value"),r.getObject("occurred_at",java.time.OffsetDateTime.class));
    private static final String ACTIVITY="""
        WITH events AS (
          SELECT 'role:'||id AS event_id,'ROLE_CHANGED' AS action,changed_by AS actor_id,
            'USER'::text AS target_type,user_id AS target_id,reason,previous_role::text AS previous_value,
            new_role::text AS new_value,changed_at AS occurred_at FROM user_role_changes
          UNION ALL SELECT 'account:'||id,'ACCOUNT_CHANGED',changed_by,'USER',user_id,reason,
            previous_active::text,new_active::text,changed_at FROM user_account_changes
          UNION ALL SELECT 'credential:'||id,'CREDENTIAL_RESET',NULL,'USER',user_id,
            'Explicit local DB-owner credential reset',NULL,NULL,changed_at FROM admin_credential_changes
          UNION ALL SELECT 'submission:'||id,'SUBMITTED',editor_id,'CONTRIBUTION',id,NULL,NULL,'PENDING',created_at FROM edit_requests
          UNION ALL SELECT 'review:'||id,decision,reviewer_id,'CONTRIBUTION',request_id,comment,'PENDING',decision,reviewed_at FROM edit_reviews
          UNION ALL SELECT 'import:'||id,'LOCALITY_IMPORT',NULL,'IMPORT_RUN',id,'Reviewed offline dataset',NULL,dataset_sha256,applied_at FROM locality_import_runs
          UNION ALL SELECT 'shared:'||id,'SHARED_'||direction,NULL,'SHARED_RUN',id,'Public dataset sharing checkpoint',NULL,dataset_sha256,recorded_at FROM shared_data_runs
        ), activity AS (SELECT e.*,u.display_name AS actor_name FROM events e LEFT JOIN app_users u ON u.id=e.actor_id)
        """;
    private static final String QUALITY="""
        WITH quality AS (
          SELECT v.id,v.name_ar,v.name_en,v.governorate,m.historical_district,
            (nullif(btrim(v.name_en),'') IS NULL OR v.latitude IS NULL OR v.longitude IS NULL
              OR nullif(btrim(v.location_description),'') IS NULL OR nullif(btrim(v.name_origin),'') IS NULL
              OR m.village_id IS NULL OR m.locality_type IS NULL OR m.locality_type='OTHER' OR m.historical_status='UNKNOWN'
              OR (nullif(btrim(v.governorate),'') IS NULL AND nullif(btrim(m.historical_district),'') IS NULL)) AS incomplete,
            (NOT EXISTS(SELECT 1 FROM village_sources s WHERE s.village_id=v.id)
              OR EXISTS(SELECT 1 FROM village_names n WHERE n.village_id=v.id AND n.source_id IS NULL)
              OR EXISTS(SELECT 1 FROM village_landmarks l WHERE l.village_id=v.id AND l.source_id IS NULL)
              OR EXISTS(SELECT 1 FROM village_agriculture a WHERE a.village_id=v.id AND a.source_id IS NULL)
              OR EXISTS(SELECT 1 FROM village_facilities f WHERE f.village_id=v.id AND f.source_id IS NULL)) AS missing_evidence,
            ((v.latitude IS NOT NULL OR v.longitude IS NOT NULL) AND NOT EXISTS(
              SELECT 1 FROM village_location_sources l WHERE l.village_id=v.id AND l.verified
                AND l.latitude=v.latitude AND l.longitude=v.longitude)) AS unverified_location,
            EXISTS(SELECT 1 FROM villages other LEFT JOIN locality_metadata om ON om.village_id=other.id
              WHERE other.id<>v.id AND qaryati_search_normalize(other.name_ar)=qaryati_search_normalize(v.name_ar)
                AND (qaryati_region_key(other.governorate) IS NOT DISTINCT FROM qaryati_region_key(v.governorate))
                AND (v.governorate IS NOT NULL OR qaryati_region_key(om.historical_district) IS NOT DISTINCT FROM qaryati_region_key(m.historical_district))) AS possible_duplicate
          FROM villages v LEFT JOIN locality_metadata m ON m.village_id=v.id
        )
        """;
}
