\getenv inventory_password INVENTORY_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_inventory LOGIN PASSWORD %L', :'inventory_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_inventory')
\gexec

SELECT 'CREATE DATABASE commercehub_inventory_db OWNER commercehub_inventory'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_inventory_db')
\gexec
