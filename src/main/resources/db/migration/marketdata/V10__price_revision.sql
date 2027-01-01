-- A number that moves whenever stored prices or fund details change, for those who keep results
-- worked out from them. Triggers rather than code, so that no way of writing can leave it behind.

CREATE TABLE marketdata.price_revision (
    id         integer PRIMARY KEY CHECK (id = 1),
    revision   bigint  NOT NULL,
    changed_by bigint  NOT NULL
);

CREATE FUNCTION marketdata.bump_price_revision() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    changed boolean;
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        changed := true;
    ELSIF TG_OP = 'INSERT' THEN
        changed := EXISTS (SELECT 1 FROM rows_after);
    ELSIF TG_OP = 'DELETE' THEN
        changed := EXISTS (SELECT 1 FROM rows_before);
    ELSE
        changed := EXISTS (SELECT * FROM rows_after EXCEPT SELECT * FROM rows_before);
    END IF;
    IF changed THEN
        -- Once a transaction: a load writes row by row, and each new version of this one row
        -- would make the next update slower.
        INSERT INTO marketdata.price_revision AS kept (id, revision, changed_by)
        VALUES (1, 1, txid_current())
        ON CONFLICT (id) DO UPDATE SET revision = kept.revision + 1, changed_by = excluded.changed_by
            WHERE kept.changed_by <> excluded.changed_by;
    END IF;
    RETURN NULL;
END
$$;

CREATE TRIGGER price_revision_insert AFTER INSERT ON marketdata.nav
    REFERENCING NEW TABLE AS rows_after
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_update AFTER UPDATE ON marketdata.nav
    REFERENCING OLD TABLE AS rows_before NEW TABLE AS rows_after
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_delete AFTER DELETE ON marketdata.nav
    REFERENCING OLD TABLE AS rows_before
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_truncate AFTER TRUNCATE ON marketdata.nav
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();

CREATE TRIGGER price_revision_insert AFTER INSERT ON marketdata.nav_scheme
    REFERENCING NEW TABLE AS rows_after
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_update AFTER UPDATE ON marketdata.nav_scheme
    REFERENCING OLD TABLE AS rows_before NEW TABLE AS rows_after
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_delete AFTER DELETE ON marketdata.nav_scheme
    REFERENCING OLD TABLE AS rows_before
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
CREATE TRIGGER price_revision_truncate AFTER TRUNCATE ON marketdata.nav_scheme
    FOR EACH STATEMENT EXECUTE FUNCTION marketdata.bump_price_revision();
