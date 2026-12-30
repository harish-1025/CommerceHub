\getenv auth_password AUTH_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_auth LOGIN PASSWORD %L', :'auth_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_auth')
\gexec

SELECT 'CREATE DATABASE commercehub_auth_db OWNER commercehub_auth'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_auth_db')
\gexec
