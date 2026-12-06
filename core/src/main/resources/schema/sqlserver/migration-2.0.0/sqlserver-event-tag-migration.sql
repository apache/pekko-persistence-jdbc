-- SPDX-License-Identifier: Apache-2.0

-- see https://github.com/apache/pekko-persistence-jdbc/pull/386

-- **************** first step ****************
-- Use the journal column types before copying data, and make the columns required after the backfill.
ALTER TABLE event_tag
    ADD persistence_id  NVARCHAR(255) NULL,
        sequence_number NUMERIC(10, 0) NULL;


-- **************** second step ****************
-- Compile the backfill after the new columns exist, even when the script is submitted as one batch.
EXEC sys.sp_executesql N'
    UPDATE event_tag
    SET persistence_id  = event_journal.persistence_id,
        sequence_number = event_journal.sequence_number
    FROM event_journal
    WHERE event_tag.event_id = event_journal.ordering;';

-- drop old FK constraint
DECLARE @fkConstraintName NVARCHAR(MAX);
DECLARE @dropFKConstraintQuery NVARCHAR(MAX);

SELECT @fkConstraintName = CONSTRAINT_NAME
FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
WHERE TABLE_NAME = 'event_tag'
  AND CONSTRAINT_TYPE = 'FOREIGN KEY';

IF @fkConstraintName IS NOT NULL
BEGIN
        SET @dropFKConstraintQuery = 'ALTER TABLE event_tag DROP CONSTRAINT ' + QUOTENAME(@fkConstraintName);
EXEC sp_executesql @dropFKConstraintQuery;
END

-- drop old PK  constraint
DECLARE @constraintName NVARCHAR(MAX);
DECLARE @dropConstraintQuery NVARCHAR(MAX);

SELECT @constraintName = CONSTRAINT_NAME
FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
WHERE TABLE_NAME = 'event_tag'
  AND CONSTRAINT_TYPE = 'PRIMARY KEY';

IF @constraintName IS NOT NULL
BEGIN
        SET @dropConstraintQuery = 'ALTER TABLE event_tag DROP CONSTRAINT ' + QUOTENAME(@constraintName);
EXEC sp_executesql @dropConstraintQuery;
END

-- Compile each dependent DDL batch after the preceding schema changes, even when the file is submitted as one batch.
EXEC sys.sp_executesql N'
    ALTER TABLE event_tag
        ALTER COLUMN persistence_id NVARCHAR(255) NOT NULL;
    ALTER TABLE event_tag
        ALTER COLUMN sequence_number NUMERIC(10, 0) NOT NULL;';

-- create new PK constraint
EXEC sys.sp_executesql N'
    ALTER TABLE event_tag
        ADD CONSTRAINT "pk_event_tag"
            PRIMARY KEY (persistence_id, sequence_number, TAG);';

-- create new FK constraint
EXEC sys.sp_executesql N'
    ALTER TABLE event_tag
        ADD CONSTRAINT "fk_event_journal_on_pk"
            FOREIGN KEY (persistence_id, sequence_number)
                REFERENCES event_journal (persistence_id, sequence_number)
                ON DELETE CASCADE;';

-- The old constraints are gone, so new writes can omit event_id.
EXEC sys.sp_executesql N'
    ALTER TABLE event_tag ALTER COLUMN event_id BIGINT NULL;';
