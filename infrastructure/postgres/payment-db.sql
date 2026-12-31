\getenv payment_password PAYMENT_DB_PASSWORD
SELECT format('CREATE ROLE commercehub_payment LOGIN PASSWORD %L', :'payment_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'commercehub_payment')
\gexec

SELECT 'CREATE DATABASE commercehub_payment_db OWNER commercehub_payment'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'commercehub_payment_db')
\gexec
