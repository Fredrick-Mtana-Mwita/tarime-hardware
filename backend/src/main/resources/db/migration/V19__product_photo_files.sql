-- Uploaded product photos live in the database: free hosting wipes the server's disk on every restart,
-- and one database backup now covers the photos too. Rows are named by the SHA-256 of their content.
CREATE TABLE app.product_photo_files (
 sha256 CHAR(64) PRIMARY KEY CHECK(sha256 ~ '^[0-9a-f]{64}$'),
 jpeg BYTEA NOT NULL CHECK(octet_length(jpeg) BETWEEN 1 AND 10485760),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- JPEG data is already compressed, so PostgreSQL should not spend time compressing it again.
ALTER TABLE app.product_photo_files ALTER COLUMN jpeg SET STORAGE EXTERNAL;
