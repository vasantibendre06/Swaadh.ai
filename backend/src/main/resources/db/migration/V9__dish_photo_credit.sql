-- Who took a dish photo and under which license, for photos the owner didn't take. Shown under the photo.
alter table dish add column image_credit varchar(300);
