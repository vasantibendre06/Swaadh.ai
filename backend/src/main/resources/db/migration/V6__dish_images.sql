-- One photo per dish, uploaded by the owner. Kept in the database so a backup has everything.
create table dish_image (
  dish_id bigint primary key references dish(id),
  content_type varchar(20) not null,
  bytes bytea not null,
  updated_at timestamp with time zone not null
);

-- Changes whenever the photo does, so phones can keep a photo cached until it changes.
alter table dish add column image_version bigint;
