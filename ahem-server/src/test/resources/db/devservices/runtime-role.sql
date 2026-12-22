do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'ahem_app') then
        create role ahem_app login password 'test-only-runtime-password';
    end if;
    execute format('revoke temporary on database %I from public', current_database());
end;
$$;

revoke create on schema public from public;
grant usage on schema public to ahem_app;
grant select, insert, update, delete on all tables in schema public to ahem_app;
grant usage, select on all sequences in schema public to ahem_app;
alter default privileges in schema public grant select, insert, update, delete on tables to ahem_app;
alter default privileges in schema public grant usage, select on sequences to ahem_app;
