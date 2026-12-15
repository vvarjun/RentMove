-- Optional tax details. An owner's PAN is shown to their own tenants, who need it for TDS (Form 26QC) and for
-- HRA claims over Rs 1 lakh a year. A GSTIN must contain the PAN; it decides CGST + SGST or IGST on RentMove fees.
CREATE TABLE tax_profiles (
  user_id     BIGINT PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
  legal_name  VARCHAR(160),
  pan         CHAR(10) CHECK (pan IS NULL OR pan ~ '^[A-Z]{5}[0-9]{4}[A-Z]$'),
  gstin       CHAR(15) CHECK (gstin IS NULL OR (pan IS NOT NULL AND substr(gstin, 3, 10) = pan)),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
