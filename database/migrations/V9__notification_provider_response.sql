-- =============================================================================
-- ClinicPilot V9: keep the WhatsApp provider's answer in the message history
--
-- Adds one nullable column. Existing rows and columns are not changed.
--
-- provider_response holds what the provider answered to the latest send
-- attempt (HTTP status and body, shortened): the message id on success, the
-- error on failure. The provider's message id itself stays in wa_message_id.
-- =============================================================================

ALTER TABLE notifications
    ADD COLUMN provider_response text,
    ADD CONSTRAINT notifications_provider_response_length
        CHECK (provider_response IS NULL OR char_length(provider_response) <= 2000);
