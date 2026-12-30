-- Product photos used to be written to the server's local disk. Free hosting wipes that disk on every
-- restart and redeploy, so the re-encoded JPEG bytes now live in PostgreSQL, keyed by their SHA-256.
-- app.product_images.file_sha256 keeps pointing at the content hash; rows here are immutable.
CREATE TABLE app.product_photo_files (
 sha CHAR(64) PRIMARY KEY CHECK(sha ~ '^[0-9a-f]{64}$'),
 content BYTEA NOT NULL,
 byte_size INTEGER NOT NULL CHECK(byte_size>0),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT product_photo_files_size_matches CHECK(octet_length(content)=byte_size)
);
