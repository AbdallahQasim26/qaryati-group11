BEGIN READ ONLY;

SELECT 'full_activity_visibility=' ||
       (pg_has_role(current_user, 'pg_read_all_stats', 'USAGE') OR
        (SELECT rolsuper FROM pg_roles WHERE rolname = current_user))::text
UNION ALL
SELECT 'other_client_sessions=' || count(*)
  FROM pg_stat_activity
 WHERE datname = current_database() AND pid <> pg_backend_pid()
   AND backend_type = 'client backend'
UNION ALL
SELECT 'other_client_transactions=' || count(*)
  FROM pg_stat_activity
 WHERE datname = current_database() AND pid <> pg_backend_pid()
   AND backend_type = 'client backend' AND xact_start IS NOT NULL
UNION ALL
SELECT 'replication_apply_workers=' || count(*)
  FROM pg_stat_activity
 WHERE datname = current_database()
   AND backend_type LIKE 'logical replication%worker'
UNION ALL
SELECT 'enabled_replication_subscriptions=' || count(*)
  FROM pg_subscription
 WHERE subenabled AND subdbid = (SELECT oid FROM pg_database WHERE datname = current_database())
UNION ALL
SELECT 'prepared_transactions=' || count(*)
  FROM pg_prepared_xacts
 WHERE database = current_database()
UNION ALL
SELECT 'pg_cron_installed_here=' ||
       EXISTS (SELECT FROM pg_extension WHERE extname = 'pg_cron')::text;

COMMIT;
