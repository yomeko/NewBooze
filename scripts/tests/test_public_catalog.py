from pathlib import Path
import runpy
import unittest

build = runpy.run_path(str(Path(__file__).resolve().parents[1] / "export-public-catalog.py"))["build"]


def fixture(size):
    rows = [
        "INSERT INTO `sake_types` (`id`, `name`) VALUES (1,'試験用');",
        "INSERT INTO `tags` (`id`, `name`, `category`) VALUES (1,'軽快','口当たり');",
        "INSERT INTO `diagnosis_questions` (`id`, `question_text`, `sort_order`) VALUES (1,'試験',1);",
        "INSERT INTO `diagnosis_choices` (`id`, `question_id`, `choice_text`) VALUES (1,1,'回答');",
        "INSERT INTO `choice_tags` (`choice_id`, `tag_id`, `weight`) VALUES (1,1,1);",
        "INSERT INTO `sake_tags` (`sake_id`, `tag_id`, `score`) VALUES (1,1,1);",
    ]
    rows.extend(f"INSERT INTO `sake` (`id`, `sake_type_id`, `name`) VALUES ({i},1,'試験{i}');"
                for i in range(1, size + 1))
    return "\n".join(rows)


class PublicCatalogTests(unittest.TestCase):
    def test_only_catalog(self):
        sql, count = build(fixture(11))
        self.assertEqual(count, 11)
        self.assertNotIn("pairing_items", sql)
        self.assertEqual(sql.count("INSERT INTO `sake` "), 11)
        self.assertNotIn("INSERT INTO `users`", sql)
        self.assertIn("CREATE TABLE IF NOT EXISTS survey_responses", sql)
        self.assertNotIn("INSERT INTO `survey_responses`", sql)
        self.assertLess(sql.index("INSERT INTO `sake`"), sql.index("INSERT INTO `sake_tags`"))

    def test_preserves_imported_urls_only_in_new_catalog(self):
        base = fixture(11)
        self.assertNotIn("ALTER TABLE `sake`", build(base)[0])
        for extra in (["purchase_url"], ["product_detail_url"], ["purchase_url", "product_detail_url"]):
            names = "".join(f", `{name}`" for name in extra)
            data = base.replace("`sake_type_id`, `name`)", "`sake_type_id`, `name`" + names + ")")
            data = "\n".join(row[:-2] + ",'https://example.invalid/sku'" * len(extra) + ");"
                             if row.startswith("INSERT INTO `sake` ") else row for row in data.splitlines())
            sql, count = build(data)
            self.assertEqual(11, count)
            self.assertEqual(sql.count("ALTER TABLE `sake`"), len(extra))
            self.assertEqual(sql.count("https://example.invalid/sku"), len(extra) * 11)
            for name in extra:
                self.assertLess(sql.index(f"ADD COLUMN `{name}`"), sql.index("START TRANSACTION;"))

    def test_refuses_seed_and_unrelated_data(self):
        for data in (fixture(10), fixture(11) + "\nINSERT INTO `pairing_items` (`id`) VALUES (1);", fixture(11) + "\nINSERT INTO `users` (`id`) VALUES (1);",
                     fixture(11) + "\nINSERT INTO `survey_responses` (`id`) VALUES (1);",
                     fixture(11) + "\nUSE another;"):
            with self.assertRaises(ValueError):
                build(data)
