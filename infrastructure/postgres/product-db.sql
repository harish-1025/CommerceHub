\getenv product_password PRODUCT_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_product LOGIN PASSWORD %L', :'product_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_product')
\gexec

SELECT 'CREATE DATABASE commercehub_product_db OWNER commercehub_product'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_product_db')
\gexec
