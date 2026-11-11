-- Sprint 8E.9 (second-redesign-plan.md; Decision 139; sprint-8e-specification.md, "Conversation titles"): a short title the model writes
-- after a conversation's first answer, kept apart from the student's own (conversations.title, V27), so a title the student wrote is
-- never replaced and blanking it gives the written one back. Null until one is written; the list then shows the first words of the
-- question, as before. It is on the conversation's own row, so it is deleted with the conversation and with the account (FR-10, DR-08).
ALTER TABLE conversations ADD COLUMN auto_title VARCHAR(60);
