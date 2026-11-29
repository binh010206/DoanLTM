BEGIN;

CREATE TABLE IF NOT EXISTS active_cards (
    card_uid text PRIMARY KEY,
    entered_at timestamptz NOT NULL
);

CREATE TABLE IF NOT EXISTS parking_logs (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_uid text NOT NULL,
    action text NOT NULL,
    result text NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((action = 'IN' AND result IN ('OPEN_IN', 'DENY_PASSBACK', 'DENY_FULL'))
        OR (action = 'OUT' AND result IN ('OPEN_OUT', 'DENY_NOT_IN')))
);

COMMIT;
