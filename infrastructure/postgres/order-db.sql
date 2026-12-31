\getenv order_password ORDER_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_order LOGIN PASSWORD %L', :'order_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_order')
\gexec

SELECT 'CREATE DATABASE commercehub_order_db OWNER commercehub_order'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_order_db')
\gexec
