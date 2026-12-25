-- Temps réel : l'appareil écoute ses seules notifications (la règle RLS s'applique aussi ici), puis relit le contenu par events().
do $$ begin
  if not exists (select 1 from pg_publication where pubname = 'supabase_realtime') then create publication supabase_realtime; end if;
  alter publication supabase_realtime add table public.notifications;
end $$;

-- Ménage toutes les heures : expirations, nettoyage, surveillance des quotas.
create extension if not exists pg_cron;
select cron.schedule('tunisoum-maintenance', '17 * * * *', 'select app.maintenance()');
select app.watch_quotas();
