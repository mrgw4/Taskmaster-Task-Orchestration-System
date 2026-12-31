CREATE TABLE jobs (
    job_name text NOT NULL,
    description text NULL,

    CONSTRAINT jobs_pkey
        PRIMARY KEY (job_name)
);

CREATE TABLE job_requirements (
    job_name text NOT NULL,
    requirement_name text NOT NULL,
    requirement_type text NOT NULL,
    mandatory boolean NOT NULL,

    CONSTRAINT job_requirements_pkey
        PRIMARY KEY (job_name, requirement_name),

    CONSTRAINT job_requirements_job_fkey
        FOREIGN KEY (job_name)
        REFERENCES jobs (job_name)
        ON DELETE RESTRICT
        ON UPDATE NO ACTION
);

CREATE TABLE requests (
    request_id text NOT NULL,
    job_name text NOT NULL,

    requirements jsonb NOT NULL,
    original_request jsonb NOT NULL,

    status text NOT NULL,
    failure_reason text NULL,

    created_at timestamptz NOT NULL,
    started_at timestamptz NULL,
    finished_at timestamptz NULL,

    authoritative_assignment_id text NULL,
    next_assignment_number bigint NOT NULL DEFAULT 1,

    CONSTRAINT requests_pkey
        PRIMARY KEY (request_id),

    CONSTRAINT requests_status_check
        CHECK (status IN (
            'QUEUED',
            'RUNNING',
            'SUCCEEDED',
            'FAILED'
        )),

    CONSTRAINT requests_next_assignment_number_check
        CHECK (next_assignment_number >= 1),

    CONSTRAINT requests_job_fkey
        FOREIGN KEY (job_name)
        REFERENCES jobs (job_name)
        ON DELETE RESTRICT
        ON UPDATE NO ACTION
);

CREATE TABLE workers (
    worker_id text NOT NULL,

    active_key_hash bytea NULL,
    active_key_expiry timestamptz NULL,

    name text NULL,
    created_at timestamptz NOT NULL,
    last_seen_at timestamptz NOT NULL,
    removed_at timestamptz NULL,

    CONSTRAINT workers_pkey
        PRIMARY KEY (worker_id),

    CONSTRAINT workers_active_key_hash_key
        UNIQUE (active_key_hash),

    CONSTRAINT workers_active_key_hash_length_check
        CHECK (
            active_key_hash IS NULL
            OR octet_length(active_key_hash) = 32
        ),

    CONSTRAINT workers_key_pair_check
        CHECK (
            (active_key_hash IS NULL AND active_key_expiry IS NULL)
            OR
            (active_key_hash IS NOT NULL AND active_key_expiry IS NOT NULL)
        ),

    CONSTRAINT workers_removal_check
        CHECK (
            (
                removed_at IS NULL
                AND active_key_hash IS NOT NULL
                AND active_key_expiry IS NOT NULL
            )
            OR
            (
                removed_at IS NOT NULL
                AND active_key_hash IS NULL
                AND active_key_expiry IS NULL
            )
        )
);

CREATE TABLE assignments (
    request_id text NOT NULL,
    assignment_id text NOT NULL,
    assignment_number bigint NOT NULL,

    worker_id text NOT NULL,
    status text NOT NULL,

    assigned_at timestamptz NOT NULL,
    finished_at timestamptz NULL,

    result_payload jsonb NULL,
    failure_information jsonb NULL,

    CONSTRAINT assignments_pkey
        PRIMARY KEY (request_id, assignment_id),

    CONSTRAINT assignments_assignment_id_key
        UNIQUE (assignment_id),

    CONSTRAINT assignments_request_number_key
        UNIQUE (request_id, assignment_number),

    CONSTRAINT assignments_status_check
        CHECK (status IN (
            'RUNNING',
            'SUCCEEDED',
            'FAILED',
            'CANCELED'
        )),

    CONSTRAINT assignments_number_check
        CHECK (assignment_number >= 1),

    CONSTRAINT assignments_id_format_check
        CHECK (
            assignment_id =
                request_id || '_' || assignment_number::text
        ),

    CONSTRAINT assignments_request_fkey
        FOREIGN KEY (request_id)
        REFERENCES requests (request_id)
        ON DELETE RESTRICT
        ON UPDATE NO ACTION,

    CONSTRAINT assignments_worker_fkey
        FOREIGN KEY (worker_id)
        REFERENCES workers (worker_id)
        ON DELETE RESTRICT
        ON UPDATE NO ACTION
);

ALTER TABLE requests
    ADD CONSTRAINT requests_authoritative_assignment_fkey
    FOREIGN KEY (
        request_id,
        authoritative_assignment_id
    )
    REFERENCES assignments (
        request_id,
        assignment_id
    )
    ON DELETE RESTRICT
    ON UPDATE NO ACTION;

CREATE INDEX requests_job_name_idx
    ON requests (job_name);

CREATE INDEX requests_status_created_at_idx
    ON requests (created_at)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE INDEX requests_authoritative_assignment_id_idx
    ON requests (authoritative_assignment_id)
    WHERE authoritative_assignment_id IS NOT NULL;

CREATE INDEX assignments_worker_status_assigned_at_idx
    ON assignments (
        worker_id,
        status,
        assigned_at
    );

CREATE INDEX assignments_status_finished_at_idx
    ON assignments (
        status,
        finished_at
    );

CREATE INDEX workers_last_seen_at_idx
    ON workers (last_seen_at);

CREATE INDEX workers_active_key_expiry_idx
    ON workers (active_key_expiry)
    WHERE active_key_expiry IS NOT NULL;

CREATE INDEX workers_active_worker_idx
    ON workers (worker_id)
    WHERE removed_at IS NULL;
