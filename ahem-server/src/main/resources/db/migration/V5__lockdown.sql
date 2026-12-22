create table lockdown (
    id smallint primary key check (id = 1),
    active boolean not null,
    entered_at timestamptz,
    entered_by varchar(128),
    lifted_at timestamptz,
    lifted_by varchar(128)
);

insert into lockdown (id, active) values (1, false);
