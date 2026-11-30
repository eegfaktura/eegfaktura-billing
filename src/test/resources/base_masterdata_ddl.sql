create schema if not exists base;

create table if not exists base.billing_masterdata
(
    participant_id                        varchar,
    participant_title_before              varchar,
    participant_firstname                 varchar,
    participant_lastname                  varchar,
    participant_title_after               varchar,
    participant_vat_id                    varchar,
    participant_tax_id                    varchar,
    participant_company_register_number   varchar,
    participant_email                     varchar,
    participant_number                    varchar,
    participant_bank_name                 varchar,
    participant_bank_iban                 varchar,
    participant_bank_owner                varchar,
    participant_sepa_mandate_reference    varchar,
    participant_sepa_mandate_issue_date   varchar,
    participant_sepa_direct_debit         varchar default 'NONE',
    metering_point_id                     varchar,
    equipment_number                      varchar,
    metering_equipment_name               varchar,
    metering_point_type                   varchar,
    tenant_id                             varchar,
    eec_id                                varchar,
    eec_name                              varchar,
    eec_vat_id                            varchar,
    eec_tax_id                            varchar,
    eec_company_register_number           varchar,
    eec_email                             varchar,
    eec_phone                             varchar,
    eec_subject_to_vat                    boolean,
    eec_street                            varchar,
    eec_zip_code                          varchar,
    eec_city                              varchar,
    eec_bank_name                         varchar,
    eec_bank_iban                         varchar,
    eec_bank_owner                        varchar,
    eec_bank_creditor_id                  varchar default 'AT12ZZZ12345678901',
    participant_street                    varchar,
    participant_zip_code                  varchar,
    participant_city                      varchar,
    tariff_type                           varchar,
    tariff_name                           varchar,
    tariff_text                           varchar,
    tariff_id                             varchar,
    tariff_version                        integer,
    tariff_billing_period                 varchar,
    tariff_use_vat                        boolean,
    tariff_vat_in_percent                 numeric,
    tariff_participant_fee                numeric,
    tariff_participant_fee_name           varchar,
    tariff_participant_fee_text           varchar,
    tariff_participant_fee_use_vat        boolean,
    tariff_participant_fee_vat_in_percent numeric,
    tariff_participant_fee_discount       numeric,
    tariff_basic_fee                      numeric,
    tariff_discount                       numeric,
    tariff_working_fee_per_consumedkwh    numeric,
    tariff_credit_amount_per_producedkwh  numeric,
    tariff_freekwh                        numeric,
    tariff_metering_point_fee             numeric,
    tariff_metering_point_fee_text        varchar,
    tariff_metering_point_vat             numeric,
    tariff_use_metering_point_fee         boolean default false,
    -- time-of-use tariff (ZVT, upstream 2026-10-21): two windows, the entity reads them
    tariff_use_time_tariff                boolean default false,
    tariff_time1_active                   boolean default false,
    tariff_time1_name                     varchar,
    tariff_time1_from                     varchar,
    tariff_time1_to                       varchar,
    tariff_time1_cent_per_kwh             numeric,
    tariff_time2_active                   boolean default false,
    tariff_time2_name                     varchar,
    tariff_time2_from                     varchar,
    tariff_time2_to                       varchar,
    tariff_time2_cent_per_kwh             numeric,
    -- joining fee (backend 20261028130000): the view's fallback is 0/false like tariff_participant_fee_*
    tariff_joining_fee                    numeric default 0,
    tariff_joining_fee_use_vat            boolean default false,
    tariff_joining_fee_vat_in_percent     numeric default 0,
    -- community type (base.eeg.area, platform#229), last column of the view
    eeg_area                              text default 'LOCAL',
    -- text of the joining fee on the invoice (backend 20261116090000, platform#260), last column of the view
    tariff_joining_fee_text               text default 'Beitrittsgebühr',
    -- legal form of the community (base.eeg.legal, platform#263), last column of the view
    eeg_legal                             text default 'verein'
);

-- joining fee (backend 20261028130000); also for a reused container whose table predates the columns
alter table base.billing_masterdata
    add column if not exists tariff_joining_fee                numeric default 0,
    add column if not exists tariff_joining_fee_use_vat        boolean default false,
    add column if not exists tariff_joining_fee_vat_in_percent numeric default 0;

-- community type (platform#229); also for a reused container whose table predates the column
alter table base.billing_masterdata
    add column if not exists eeg_area text default 'LOCAL';

-- joining fee text (platform#260); also for a reused container whose table predates the column
alter table base.billing_masterdata
    add column if not exists tariff_joining_fee_text text default 'Beitrittsgebühr';

-- legal form (platform#263); also for a reused container whose table predates the column
alter table base.billing_masterdata
    add column if not exists eeg_legal text default 'verein';
