/*
 * Runs after every start of the server, with the migration role. Whoever was granted write access to the
 * tables (the runtime role, through default privileges or a manual grant) keeps audit_event append-only,
 * may purge it only through purge_audit_events, and loses every right on the schema history table. It
 * names no role and does nothing when no other role has been granted anything.
 */
do $$
declare
    holder record;
begin
    for holder in
        select case when acl.grantee = 0 then 'public' else quote_ident(pg_get_userbyid(acl.grantee)) end as name,
               bool_or(acl.privilege_type = 'INSERT') as inserts
        from pg_class c cross join lateral aclexplode(c.relacl) acl
        where c.oid = '"${flyway:defaultSchema}".audit_event'::regclass
          and acl.grantee <> c.relowner
          and acl.privilege_type in ('INSERT', 'UPDATE', 'DELETE', 'TRUNCATE')
        group by acl.grantee
    loop
        execute format('revoke update, delete, truncate, references, trigger on %s from %s',
                       '"${flyway:defaultSchema}".audit_event', holder.name);
        if holder.inserts then
            execute format('grant execute on function %s(timestamptz, integer) to %s',
                           '"${flyway:defaultSchema}".purge_audit_events', holder.name);
        end if;
    end loop;

    for holder in
        select distinct case when acl.grantee = 0 then 'public' else quote_ident(pg_get_userbyid(acl.grantee)) end as name
        from pg_class c cross join lateral aclexplode(c.relacl) acl
        where c.oid = to_regclass('"${flyway:defaultSchema}"."${flyway:table}"')
          and acl.grantee <> c.relowner
          and acl.privilege_type in ('INSERT', 'UPDATE', 'DELETE')
    loop
        execute format('revoke all on %s from %s', '"${flyway:defaultSchema}"."${flyway:table}"', holder.name);
    end loop;
end;
$$;
