-- Last known account status of every restaurant owner, fed by users-service events.
-- source_version is the user's version in users-service: an older event never overwrites a newer one.
-- A row exists even for owners that have no restaurant yet, so a restaurant created later starts hidden.
CREATE TABLE owner_statuses (
                                user_id        UUID PRIMARY KEY,
                                suspended      BOOLEAN     NOT NULL,
                                source_version INTEGER     NOT NULL,
                                updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);