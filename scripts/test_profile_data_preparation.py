import importlib
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest


census = importlib.import_module("prepare-census-enrichment")
infrastructure = importlib.import_module("prepare-pcbs-infrastructure")


class ProfileDataPreparationTests(unittest.TestCase):
    def test_census_extracts_a_wrapped_locality_and_checks_its_subtotals(self):
        header = "Population* in Palestine by Locality and Sex, 2017\n"
        ordinary = "".join(f"Locality {code}   1   2   3   {code}   Label\n"
                           for code in range(11001, 11501))
        wrapped = "Um Al-Nnaser (Al Qaraya al   552681   Label\nBadawiya)   2,359   2,378   4,737\n"
        with TemporaryDirectory() as temp:
            path = Path(temp) / "page.txt"
            path.write_text(header + ordinary + wrapped, encoding="utf-8")
            self.assertEqual(census.census([path])["552681"], ("Um Al-Nnaser (Al Qaraya al Badawiya)", 4737))
            path.write_text(header + ordinary + wrapped.replace("4,737", "4,738"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "552681"):
                census.census([path])

    def test_infrastructure_uses_exact_governorate_and_camp_code(self):
        inventory = {"rows": [
            {"wikidata": "Q1", "historicalStatus": "CURRENT", "governorate": "Rafah",
             "pcbs": "24753495", "nameAr": "Rafah Camp", "nameEn": "Rafah Camp"},
            {"wikidata": "Q2", "historicalStatus": "CURRENT", "governorate": "Khan Yunis",
             "pcbs": "24753495", "nameAr": "Rafah Camp", "nameEn": "Rafah Camp"},
            {"wikidata": "Q3", "historicalStatus": "DEPOPULATED", "governorate": "Rafah",
             "pcbs": "24753495", "nameAr": "Rafah Camp", "nameEn": "Rafah Camp"}]}
        geography = [{"GOVCODE": "2475", "LOCCODE": "24753495", "NAMEAR": "Rafah Camp",
                      "NAMEEN": "Rafah Camp"}]
        index = {("Rafah", "753495"): ("pcbs", "Rafah Camp", "Available",
                                      "Not Available", "Available", "Available")}
        selected = infrastructure.curated(inventory, geography, index, [],
                                          {"sources": [], "localities": []}, {})
        self.assertEqual([row["qid"] for row in selected["localities"]], ["Q1"])
        fact = selected["localities"][0]["facts"][0]
        self.assertEqual(fact["source"], "pcbs")
        self.assertIn("2015", fact["description"])
        self.assertIn("شبكة الصرف الصحي غير متوفرة", fact["description"])
