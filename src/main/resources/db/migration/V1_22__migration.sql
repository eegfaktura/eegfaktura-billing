-- Mail template fallback as a column (CQ 261205-mm1-2, platform#280): true when the last mail run of the run sent the
-- default text because the EEG's own mail text could not be used. Before, BillingRunDTO.mailTemplateFallback searched
-- the stored send protocol for the note. Existing runs whose protocol holds the note get true, so they keep their
-- flag; repeating the update changes nothing. An older image ignores the column (inserts get the default).
alter table if exists billing_run add column if not exists mail_template_fallback boolean not null default false;

update billing_run set mail_template_fallback = true
where not mail_template_fallback
  and position('HINWEIS: Die angepasste E-Mail-Vorlage konnte nicht verwendet werden, es wurde der Standardtext versendet.'
               in send_mail_protocol) > 0;
