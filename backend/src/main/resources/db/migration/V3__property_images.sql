-- Multiple photos per property. The first image also remains the cover in properties.image_url.
create table property_images (
  id bigserial primary key,
  property_id bigint not null references properties(id) on delete cascade,
  url varchar(1000) not null,
  sort_order int not null default 0,
  created_at timestamptz not null default now()
);
create index idx_property_images_property on property_images(property_id, sort_order);
