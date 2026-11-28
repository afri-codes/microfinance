-- SMS delivery receipts (BP-44). MessageStatus gains DELIVERED: EnumCheckConstraints widens the CHECK constraint at start-up.
alter table notification_messages add column if not exists delivery_ref varchar(40);
alter table notification_messages add column if not exists delivery_reported_at timestamp(6);
create index if not exists ix_notification_delivery_ref on notification_messages (delivery_ref);
