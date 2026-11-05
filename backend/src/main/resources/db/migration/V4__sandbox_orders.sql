create table sandbox_orders (
  order_id varchar(100) primary key,
  invoice_id bigint not null references rent_invoices(id),
  tenant_id bigint not null references app_users(id),
  amount_paise bigint not null,
  payment_id varchar(100) unique,
  created_at timestamptz not null default now()
);
