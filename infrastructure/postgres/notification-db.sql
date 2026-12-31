\getenv notification_password NOTIFICATION_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_notification LOGIN PASSWORD %L', :'notification_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_notification')
\gexec

SELECT 'CREATE DATABASE commercehub_notification_db OWNER commercehub_notification'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_notification_db')
\gexec
