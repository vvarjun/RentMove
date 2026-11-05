-- Rental operations: agreements, rent invoices, utility bills, payments,
-- auto-debit mandates, owner subscriptions and platform commission.

CREATE TABLE subscriptions (
    id BIGSERIAL PRIMARY KEY,
    owner_id BIGINT NOT NULL UNIQUE REFERENCES app_users(id),
    plan VARCHAR(16) NOT NULL DEFAULT 'FREE' CHECK (plan IN ('FREE','PREMIUM')),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','CANCELLED')),
    price NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (price >= 0),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE agreements (
    id BIGSERIAL PRIMARY KEY,
    property_id BIGINT NOT NULL REFERENCES properties(id),
    owner_id BIGINT NOT NULL REFERENCES app_users(id),
    tenant_id BIGINT NOT NULL REFERENCES app_users(id),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','PENDING_TENANT','ACTIVE','TERMINATED','CANCELLED')),
    term_type VARCHAR(20) NOT NULL DEFAULT 'LONG_TERM' CHECK (term_type IN ('SHORT_TERM','LONG_TERM')),
    rent_amount NUMERIC(14,2) NOT NULL CHECK (rent_amount > 0),
    deposit_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (deposit_amount >= 0),
    billing_day INT NOT NULL DEFAULT 1 CHECK (billing_day BETWEEN 1 AND 28),
    start_date DATE NOT NULL,
    end_date DATE,
    commission_percent NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (commission_percent >= 0),
    commission_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (commission_amount >= 0),
    commission_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (commission_status IN ('PENDING','PAID','WAIVED')),
    auto_debit_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    signed_at TIMESTAMPTZ,
    terminated_at TIMESTAMPTZ,
    CHECK (tenant_id <> owner_id),
    CHECK (end_date IS NULL OR end_date > start_date)
);
CREATE UNIQUE INDEX uq_agreements_active_property ON agreements(property_id) WHERE status = 'ACTIVE';
CREATE INDEX idx_agreements_owner ON agreements(owner_id, status);
CREATE INDEX idx_agreements_tenant ON agreements(tenant_id, status);

CREATE TABLE rent_invoices (
    id BIGSERIAL PRIMARY KEY,
    agreement_id BIGINT NOT NULL REFERENCES agreements(id),
    owner_id BIGINT NOT NULL REFERENCES app_users(id),
    tenant_id BIGINT NOT NULL REFERENCES app_users(id),
    invoice_number VARCHAR(40) NOT NULL UNIQUE,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    due_date DATE NOT NULL,
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    amount_paid NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (amount_paid >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','PARTIALLY_PAID','PAID','OVERDUE','VOID')),
    paid_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (agreement_id, period_start)
);
CREATE INDEX idx_rent_invoices_owner ON rent_invoices(owner_id, due_date);
CREATE INDEX idx_rent_invoices_tenant ON rent_invoices(tenant_id, due_date);

CREATE TABLE utility_bills (
    id BIGSERIAL PRIMARY KEY,
    agreement_id BIGINT NOT NULL REFERENCES agreements(id),
    property_id BIGINT NOT NULL REFERENCES properties(id),
    owner_id BIGINT NOT NULL REFERENCES app_users(id),
    tenant_id BIGINT NOT NULL REFERENCES app_users(id),
    bill_type VARCHAR(20) NOT NULL CHECK (bill_type IN ('WATER','ELECTRICITY','INTERNET','MAINTENANCE','OTHER')),
    provider VARCHAR(120),
    bill_number VARCHAR(80),
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    due_date DATE NOT NULL,
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    status VARCHAR(16) NOT NULL DEFAULT 'UNPAID' CHECK (status IN ('UNPAID','PAID','VOID')),
    paid_at TIMESTAMPTZ,
    note VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_utility_bills_owner ON utility_bills(owner_id, due_date);
CREATE INDEX idx_utility_bills_tenant ON utility_bills(tenant_id, due_date);

CREATE TABLE debit_mandates (
    id BIGSERIAL PRIMARY KEY,
    agreement_id BIGINT NOT NULL UNIQUE REFERENCES agreements(id),
    tenant_id BIGINT NOT NULL REFERENCES app_users(id),
    method VARCHAR(24) NOT NULL CHECK (method IN ('UPI_AUTOPAY','ENACH','CARD_MANDATE')),
    mandate_reference VARCHAR(80) NOT NULL UNIQUE,
    max_amount NUMERIC(14,2) CHECK (max_amount IS NULL OR max_amount > 0),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','REVOKED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ
);

CREATE TABLE payments (
    id BIGSERIAL PRIMARY KEY,
    payment_type VARCHAR(20) NOT NULL CHECK (payment_type IN ('RENT','BILL','DEPOSIT','COMMISSION','SUBSCRIPTION')),
    invoice_id BIGINT REFERENCES rent_invoices(id),
    bill_id BIGINT REFERENCES utility_bills(id),
    agreement_id BIGINT REFERENCES agreements(id),
    subscription_id BIGINT REFERENCES subscriptions(id),
    payer_id BIGINT NOT NULL REFERENCES app_users(id),
    payee_id BIGINT REFERENCES app_users(id),
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    method VARCHAR(24) NOT NULL CHECK (method IN ('UPI','CARD','NETBANKING','BANK_TRANSFER','CASH','AUTO_DEBIT','MOCK')),
    reference VARCHAR(120) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' CHECK (status IN ('SUCCESS','PENDING','FAILED')),
    paid_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    recorded_by BIGINT REFERENCES app_users(id),
    note VARCHAR(500)
);
CREATE INDEX idx_payments_payer ON payments(payer_id, paid_at);
CREATE INDEX idx_payments_payee ON payments(payee_id, paid_at);
CREATE INDEX idx_payments_invoice ON payments(invoice_id);
CREATE INDEX idx_payments_bill ON payments(bill_id);
