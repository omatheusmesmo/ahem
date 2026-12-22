/*
 * The only way to delete audit events for a role that has no DELETE on audit_event. It runs with the
 * rights of its owner, so it checks its own arguments: whoever calls it cannot remove an event younger
 * than 29 days (one day below the 30 day minimum of the retention settings, so that clock drift between
 * the server and the database never refuses a legitimate purge) nor more than 5000 events at a time.
 */
create function purge_audit_events(cutoff timestamptz, batch_limit integer) returns integer
    language plpgsql
    security definer
    set search_path = pg_catalog, pg_temp
as $$
declare
    removed integer;
begin
    if cutoff is null or cutoff > now() - interval '29 days' then
        raise exception 'audit events younger than 29 days cannot be purged' using errcode = 'check_violation';
    end if;
    if batch_limit is null or batch_limit < 1 or batch_limit > 5000 then
        raise exception 'the batch limit must be between 1 and 5000' using errcode = 'check_violation';
    end if;
    delete from "${flyway:defaultSchema}".audit_event where id = any(array(
        select e.id from "${flyway:defaultSchema}".audit_event e where e.at < cutoff order by e.at, e.id limit batch_limit));
    get diagnostics removed = row_count;
    return removed;
end;
$$;

revoke all on function purge_audit_events(timestamptz, integer) from public;
