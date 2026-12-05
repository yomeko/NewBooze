-- 共通4問に中立回答を追加する。既存の設問・回答・加点・履歴は更新しない。
-- 接続先を確認してバックアップ後、診断初期データのあるDBに実行する。
-- 同じDBへ再実行しても追加しない。中立回答にはchoice_tagsを作らない。
START TRANSACTION;
INSERT INTO diagnosis_choices (question_id, choice_text)
SELECT q.id, 'まだわからない・どちらでもよい'
FROM diagnosis_questions q
WHERE q.question_text IN ('まず、気分に近い一杯は？', '口当たりの好みは？', '合わせたい場面は？', '甘さの印象は？')
  AND NOT EXISTS (
    SELECT 1 FROM diagnosis_choices c
    WHERE c.question_id = q.id AND c.choice_text = 'まだわからない・どちらでもよい'
  );
COMMIT;
