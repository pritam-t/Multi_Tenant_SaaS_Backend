-- The audit trail can only grow (spec 9.6). This stops the application and ordinary SQL from
-- rewriting history. It is "append-only", not "tamper-evident": the table owner could still drop
-- the triggers. A separate database role without UPDATE/DELETE would be the next step.

CREATE FUNCTION public.reject_audit_log_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'public.audit_log is append-only (% rejected)', TG_OP;
END;
$$;

CREATE TRIGGER trg_audit_log_no_update_or_delete
    BEFORE UPDATE OR DELETE ON public.audit_log
    FOR EACH ROW EXECUTE FUNCTION public.reject_audit_log_change();

-- TRUNCATE does not fire row triggers.
CREATE TRIGGER trg_audit_log_no_truncate
    BEFORE TRUNCATE ON public.audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION public.reject_audit_log_change();

-- For the audit listing without a tenant filter, newest first.
CREATE INDEX idx_audit_log_created ON public.audit_log (created_at DESC);
