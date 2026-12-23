/*
 * A migration that reads or writes rows must see all of them, also when the role that owns the tables is not a
 * superuser and the row level security is therefore forced on it. The setting ends with the migration's
 * transaction.
 */
select set_config('ahem.across_owners', 'on', true);
