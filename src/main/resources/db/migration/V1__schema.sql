create table users (
 id uuid primary key, full_name varchar(80) not null, email varchar(254) unique not null,
 password_hash text not null, role varchar(10) not null check(role in ('MENTOR','STUDENT')),
 created_at timestamptz not null, updated_at timestamptz not null
);
create table sessions (
 id uuid primary key, session_name varchar(80) not null, mentor_id uuid not null references users,
 student_id uuid references users, invite_token_hash text unique not null, language varchar(20) not null,
 status varchar(12) not null check(status in ('WAITING','ACTIVE','ENDED')),
 created_at timestamptz not null, started_at timestamptz, ended_at timestamptz,
 check(mentor_id<>student_id)
);
create index mentor_history on sessions(mentor_id,created_at);
create index student_history on sessions(student_id,created_at);
create table messages (
 id uuid primary key, session_id uuid not null references sessions, sender_id uuid not null references users,
 message text not null, created_at timestamptz not null
);
create index chat_history on messages(session_id,created_at);
create table code_snapshots (
 id uuid primary key, session_id uuid unique not null references sessions, code text not null,
 language varchar(20) not null, revision bigint not null, updated_at timestamptz not null
);
create table refresh_tokens (
 id varchar(64) primary key, user_id uuid not null references users, expires timestamptz not null
);
