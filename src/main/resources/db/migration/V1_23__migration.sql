-- Send report stage 1 and two billing settings (platform#252, platform#305).
-- 1. What changes: billing_config gets cc_to_eeg (copy of each mail to the EEG, default false) and print_issuer_phone
--    (print the EEG phone number on documents and in the mail contact block, default true); billing_document gets the
--    outcome of the last mail hand-over (mail_outcome HANDED_OVER / INVALID_ADDRESS / NO_MAIL_DOMAIN / FAILED,
--    mail_outcome_at, mail_outcome_detail, all null = never mailed); billing_run gets mail_domain_check
--    (CHECKED / UNAVAILABLE / OFF) of the last mail run.
-- 2. Data migration / defaults: no data is moved. Existing config rows get cc_to_eeg = false, i.e. the copy to the EEG
--    stops for every EEG (decided, announced in the release), and print_issuer_phone = true (documents unchanged).
--    Existing documents and runs keep null outcome / domain check, so earlier mail runs have no send report.
-- 3. Compatibility: an older image ignores the new columns (config inserts get the defaults); a newer image over the
--    old schema is not supported. The migration is repeatable (if not exists).
-- 4. Rollback: manual, none needed for operation: alter table ... drop column for the six columns (the old image does
--    not read them; the copy to the EEG returns with the old image).
-- 5. Verification: select cc_to_eeg, print_issuer_phone, count(*) from billingj.billing_config group by 1, 2;
--    select mail_outcome, count(*) from billingj.billing_document group by 1; after a mail run: mail_domain_check of
--    billing_run is set and every mailed document has a mail_outcome.
alter table billing_config add column if not exists cc_to_eeg boolean not null default false;
alter table billing_config add column if not exists print_issuer_phone boolean not null default true;

alter table billing_document add column if not exists mail_outcome varchar(255);
alter table billing_document add column if not exists mail_outcome_at timestamp with time zone;
alter table billing_document add column if not exists mail_outcome_detail varchar(1000);

alter table billing_run add column if not exists mail_domain_check varchar(255);
