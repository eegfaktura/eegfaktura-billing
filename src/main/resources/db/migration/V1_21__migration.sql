-- Legal form of the issuing community when the document was created (platform#263): picks the label of the register
-- number on the PDF (verein -> ZVR-Zahl, genossenschaft/gesellschaft -> Firmenbuchnummer, keine -> Registernummer).
-- Additive, no backfill: existing documents keep NULL (label "Firmennummer"); their PDFs are never rendered again.
-- An older image ignores the column.
alter table billing_document add column if not exists issuer_legal_form varchar;
