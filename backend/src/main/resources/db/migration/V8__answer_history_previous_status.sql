-- Keeps the question's answer_status from before an AI answer replaced it, so Undo can restore it exactly.
ALTER TABLE question_answer_history ADD COLUMN previous_status VARCHAR(20);