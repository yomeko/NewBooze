-- 既存の設問・回答を保持する。101〜103 は簡単診断、104〜106 は任意の追加診断。
-- 既存DBは適用前に同じ表示順を別の質問が使用していないことを確認する。
SET NAMES utf8mb4;
START TRANSACTION;
INSERT INTO diagnosis_questions (sort_order, question_text)
SELECT v.ord, v.prompt FROM (
  SELECT 101 AS ord, '普段はどんな飲み物が好きですか？' AS prompt
  UNION ALL SELECT 102, 'どんな香りが好きですか？'
  UNION ALL SELECT 103, 'どんなときに飲みたいですか？'
  UNION ALL SELECT 104, 'レモンのような酸味はどのくらい好きですか？'
  UNION ALL SELECT 105, 'どちらの飲みごたえが好みですか？'
  UNION ALL SELECT 106, '飲んだ後は、どちらが好みですか？'
) v WHERE NOT EXISTS (SELECT 1 FROM diagnosis_questions q WHERE q.question_text = v.prompt AND q.sort_order = v.ord);

INSERT INTO diagnosis_choices (question_id, choice_text)
SELECT q.id, v.label FROM (
  SELECT 101 AS ord, 0 AS pos, '甘いジュース' AS label
  UNION ALL SELECT 101, 1, 'ほんのり甘い紅茶'
  UNION ALL SELECT 101, 2, '無糖のお茶や炭酸水'
  UNION ALL SELECT 101, 3, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 102, 4, '果物のように華やかな香り'
  UNION ALL SELECT 102, 5, '炊きたてのごはんのような香り'
  UNION ALL SELECT 102, 6, 'ほのかに香るもの'
  UNION ALL SELECT 102, 7, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 103, 8, '食事と一緒に'
  UNION ALL SELECT 103, 9, '友達との集まりで'
  UNION ALL SELECT 103, 10, '一人でゆっくり'
  UNION ALL SELECT 103, 11, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 104, 12, '爽やかな酸味が好き'
  UNION ALL SELECT 104, 13, '酸味は控えめが好き'
  UNION ALL SELECT 104, 14, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 105, 15, 'さらりと軽い'
  UNION ALL SELECT 105, 16, 'コクがあって濃厚'
  UNION ALL SELECT 105, 17, 'まだわからない・どちらでもよい'
  UNION ALL SELECT 106, 18, 'すっと味が消える'
  UNION ALL SELECT 106, 19, '味の余韻が長く続く'
  UNION ALL SELECT 106, 20, 'まだわからない・どちらでもよい'
) v JOIN diagnosis_questions q ON q.sort_order = v.ord
WHERE NOT EXISTS (SELECT 1 FROM diagnosis_choices c WHERE c.question_id = q.id AND c.choice_text = v.label)
ORDER BY v.pos;

INSERT INTO choice_tags (choice_id, tag_id, weight)
SELECT c.id, t.id, v.points FROM (
  SELECT 101 AS ord, '甘いジュース' AS label, '甘口' AS tag, 5 AS points
  UNION ALL SELECT 101, 'ほんのり甘い紅茶', '甘口', 2
  UNION ALL SELECT 101, 'ほんのり甘い紅茶', '軽快', 2
  UNION ALL SELECT 101, '無糖のお茶や炭酸水', '辛口', 4
  UNION ALL SELECT 101, '無糖のお茶や炭酸水', '軽快', 2
  UNION ALL SELECT 102, '果物のように華やかな香り', 'フルーティー', 5
  UNION ALL SELECT 102, '炊きたてのごはんのような香り', '旨口', 4
  UNION ALL SELECT 102, 'ほのかに香るもの', '軽快', 3
  UNION ALL SELECT 103, '食事と一緒に', '旨口', 3
  UNION ALL SELECT 103, '食事と一緒に', '辛口', 2
  UNION ALL SELECT 103, '友達との集まりで', 'フルーティー', 2
  UNION ALL SELECT 103, '友達との集まりで', '軽快', 2
  UNION ALL SELECT 103, '一人でゆっくり', '旨口', 2
  UNION ALL SELECT 103, '一人でゆっくり', '甘口', 1
  UNION ALL SELECT 104, '爽やかな酸味が好き', '酸味', 5
  UNION ALL SELECT 104, '酸味は控えめが好き', '旨口', 2
  UNION ALL SELECT 104, '酸味は控えめが好き', '甘口', 1
  UNION ALL SELECT 105, 'さらりと軽い', '軽快', 5
  UNION ALL SELECT 105, 'コクがあって濃厚', '濃醇', 5
  UNION ALL SELECT 106, 'すっと味が消える', '辛口', 3
  UNION ALL SELECT 106, 'すっと味が消える', '軽快', 2
  UNION ALL SELECT 106, '味の余韻が長く続く', '濃醇', 3
  UNION ALL SELECT 106, '味の余韻が長く続く', '旨口', 2
) v JOIN diagnosis_questions q ON q.sort_order = v.ord
JOIN diagnosis_choices c ON c.question_id = q.id AND c.choice_text = v.label
JOIN tags t ON t.name = v.tag
WHERE NOT EXISTS (SELECT 1 FROM choice_tags ct WHERE ct.choice_id = c.id AND ct.tag_id = t.id);

-- 蔵元の商品説明をもとにしたサイト内の比較用スコア。既存の点数は変更しない。
-- 確認日 2026-12-21　https://dassai.com/product/main/45.html
-- https://www.hakkaisan.co.jp/sake/honjyozo/　https://www.dewazakura.co.jp/item/cat03/oka.html
INSERT INTO sake_tags (sake_id, tag_id, score)
SELECT s.id, t.id, v.points FROM (
  SELECT '獺祭 純米大吟醸45' AS product, 'フルーティー' AS tag, 5 AS points
  UNION ALL SELECT '獺祭 純米大吟醸45', '甘口', 4
  UNION ALL SELECT '八海山 特別本醸造', '軽快', 5
  UNION ALL SELECT '八海山 特別本醸造', '辛口', 3
  UNION ALL SELECT '出羽桜 桜花吟醸', 'フルーティー', 5
  UNION ALL SELECT '出羽桜 桜花吟醸', '軽快', 4
) v JOIN sake s ON s.name = v.product JOIN tags t ON t.name = v.tag
WHERE NOT EXISTS (SELECT 1 FROM sake_tags st WHERE st.sake_id = s.id AND st.tag_id = t.id);
COMMIT;
