-- Runs once when the test PostgreSQL container starts, before Flyway.
-- The API connects as clinicpilot_api: a plain member of clinicpilot_app that
-- owns nothing, so row-level security applies to it exactly as in production.
CREATE ROLE clinicpilot_app NOLOGIN;
CREATE ROLE clinicpilot_api LOGIN PASSWORD 'api-test-password' IN ROLE clinicpilot_app;
