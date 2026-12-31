\getenv cart_password CART_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_cart LOGIN PASSWORD %L', :'cart_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_cart')
\gexec

SELECT 'CREATE DATABASE commercehub_cart_db OWNER commercehub_cart'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_cart_db')
\gexec
