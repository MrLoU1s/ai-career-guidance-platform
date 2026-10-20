-- W3 Stage 3 (Decision 73): the student's own words about what they enjoy, kept on the profile only if the student saves them.
--
-- One nullable text column on the profile row, so it is erased with the row when the account is deleted (V6 and V2 cascade) and
-- no purge path needs to know about it. It is never part of the profile text the recommender encodes for the main list
-- (Decision 56); it is ranked on its own for the list "Careers close to what you said you enjoy". Null means no note.
-- The cap mirrors ProfileLimits.MAX_ASPIRATION_LENGTH.
ALTER TABLE student_profiles
    ADD COLUMN aspiration text,
    ADD CONSTRAINT ck_student_profiles_aspiration_length CHECK (aspiration IS NULL OR char_length(aspiration) <= 400);
