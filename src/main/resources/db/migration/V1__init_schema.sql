CREATE TABLE accounts (
                          id              uuid PRIMARY KEY,
                          account_number  varchar(20)  NOT NULL,
                          holder_name     varchar(100) NOT NULL,
                          balance         numeric(19,2) NOT NULL,
                          currency        varchar(3)   NOT NULL,
                          status          varchar(20)  NOT NULL,
                          version         bigint,
                          created_at      timestamp(6) with time zone NOT NULL,
                          updated_at      timestamp(6) with time zone NOT NULL,
                          CONSTRAINT uk_accounts_account_number UNIQUE (account_number),
                          CONSTRAINT chk_accounts_balance_non_negative CHECK (balance >= 0)
);

CREATE TABLE transactions (
                              id                     uuid PRIMARY KEY,
                              reference_id           varchar(64)  NOT NULL,
                              source_account_id      uuid NOT NULL REFERENCES accounts (id),
                              destination_account_id uuid NOT NULL REFERENCES accounts (id),
                              amount                 numeric(19,2) NOT NULL,
                              currency               varchar(3)   NOT NULL,
                              status                 varchar(20)  NOT NULL,
                              description            varchar(255),
                              created_at             timestamp(6) with time zone NOT NULL,
                              CONSTRAINT uk_transactions_reference_id UNIQUE (reference_id)
);

CREATE INDEX idx_transactions_source      ON transactions (source_account_id);
CREATE INDEX idx_transactions_destination ON transactions (destination_account_id);