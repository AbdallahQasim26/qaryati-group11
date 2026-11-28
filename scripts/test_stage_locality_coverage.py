import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("coverage_stage", Path(__file__).with_name("stage-locality-coverage.py"))
stage = importlib.util.module_from_spec(spec)
spec.loader.exec_module(stage)
review_spec = importlib.util.spec_from_file_location("coverage_review", Path(__file__).with_name("prepare-coverage-review.py"))
review = importlib.util.module_from_spec(review_spec)
review_spec.loader.exec_module(review)


class LocalityCoverageTest(unittest.TestCase):
    def test_a_draft_never_includes_unverified_map_coordinates(self):
        candidate = {"nameAr": "تجمع تجريبي", "nameEn": "Test", "geographicRegion": "GAZA_STRIP",
                     "governorate": "Gaza", "localityType": "CAMP", "historicalStatus": "CURRENT",
                     "coordinates": {"latitude": 0, "longitude": 0}, "verifiedOn": None,
                     "classificationSource": "evidence", "identitySource": "source"}
        sources = {"evidence": {"title": "Fixture", "publisher": "Fixture", "url": "https://example.test/site"},
                   "source": {"url": "https://example.test/identity"}}
        proposal = review.contribution_draft(candidate, sources)
        self.assertEqual(proposal["draft"]["localityType"], "CAMP")
        self.assertNotIn("coordinates", proposal["draft"])
        self.assertNotIn("verifiedOn", proposal["draft"])

    def test_name_hints_group_transitively_without_equating_identities(self):
        rows = [
            {"key":"POM:iqrit","otherNameMatches":["X"],"state":"POTENTIAL_MATCH","baselineMatches":["Q2915678"]},
            {"key":"X","otherNameMatches":["POM:iqrit","Y"],"state":"PENDING_VERIFICATION"},
            {"key":"Y","otherNameMatches":["X"],"state":"PENDING_VERIFICATION"},
        ]
        audit = review.match_audit(rows, [], [])
        self.assertEqual(audit["nameGroupCount"], 1)
        self.assertEqual(audit["byComparisonAction"], {"KEEP_EXISTING": 1})
        self.assertEqual(audit["nameGroups"][0]["unresolved"], ["X", "Y"])

    def test_arcgis_rejects_shifted_page_even_if_total_matches(self):
        page = {"features": [{"attributes": {"OBJECTID": 4}}]}
        with patch.object(stage, "arcgis", side_effect=[{"count": 2}, page, page]), patch.object(stage.time, "sleep"):
            with self.assertRaisesRegex(ValueError, "changed during retrieval"):
                stage.pcbs_rows(1)

    def test_mediawiki_stops_on_repeated_token(self):
        response = {"continue": {"continue": "-||", "cmcontinue": "same"}, "query": {"categorymembers": []}}
        with patch.object(stage, "fetch", return_value=response), patch.object(stage.time, "sleep"):
            with self.assertRaisesRegex(ValueError, "repeated"):
                stage.wikipedia_categories("ar", ("category",), 1)

    def test_mediawiki_follows_continuation_and_deduplicates_members(self):
        entry = {"pageid": 1, "title": "Discovery entry"}
        responses = [
            {"query": {"categorymembers": [entry]}, "continue": {"continue": "-||", "cmcontinue": "second"}},
            {"query": {"categorymembers": [entry]}},
        ]
        with patch.object(stage, "fetch", side_effect=responses) as fetch, patch.object(stage.time, "sleep"):
            self.assertEqual(stage.wikipedia_categories("en", ("Category:Example",), 1), [entry])
            self.assertIn("cmcontinue=second", fetch.call_args.args[0])

    def test_name_or_external_identifier_overlap_never_generates_new_draft(self):
        baseline = [{"key": "existing", "nameAr": "مخيم اختبار", "nameEn": "Synthetic Camp"}]
        row = {"LOCCODE": "24559999", "REGIONCODE": "2", "GOVCODE": "2455",
               "NAMEAR": "مُخَيّم اختبار", "NAMEEN": "Synthetic-Camp"}
        candidates, _ = stage.classify_candidates([row], [], baseline)
        self.assertEqual(candidates[0]["state"], "POTENTIAL_MATCH")
        with self.assertRaisesRegex(ValueError, "reconciliation"):
            stage.gaza_contribution({"candidates": candidates}, "PCBS:24559999", "Compared sources")
        candidates, counts = stage.classify_candidates([row, row], [], [])
        self.assertEqual(counts["repeatedExternalIdentifiers"], 1)
        self.assertEqual(candidates[0]["state"], "IDENTIFIER_CONFLICT")

    def test_draft_contains_only_sourced_identity_and_evidence(self):
        row = {"LOCCODE": "24659999", "REGIONCODE": "2", "GOVCODE": "2465",
               "NAMEAR": "تجمع تجريبي", "NAMEEN": "Synthetic locality"}
        candidates, _ = stage.classify_candidates([row], [], [])
        evidence = {"candidates": candidates, "retrievedOn": "2026-11-28"}
        draft = stage.gaza_contribution(evidence, "PCBS:24659999", "Compared independent sources")
        self.assertEqual(draft["draft"]["governorate"], "Deir al-Balah")
        self.assertEqual(set(draft["draft"]), {"nameAr", "nameEn", "governorate"})
        self.assertIn("24659999", draft["evidence"]["note"])
        self.assertEqual(draft["changeType"], "CREATE")
        with self.assertRaises(ValueError):
            stage.gaza_contribution(evidence, "PCBS:24659999", " ")

    def test_invalid_coordinates_are_omitted(self):
        def point(coordinates):
            return stage.provider_point({"geometry": {"type": "Point", "coordinates": coordinates}})
        self.assertIsNone(point([True, 5]))
        self.assertIsNone(point([40, 91]))
        self.assertEqual(point([40, 15]), {"longitude": 40, "latitude": 15})

    def test_proximity_is_a_hint_and_never_a_merge(self):
        baseline = [{"key": "existing", "nameAr": "تجمع أول", "coordinates": {"latitude": 15, "longitude": 40}}]
        place = {"properties": {"group": "Palestinian", "slug": "different-site", "name_ar": "تجمع مختلف"},
                 "geometry": {"type": "Point", "coordinates": [40.001, 15]}}
        rows, _ = stage.classify_candidates([], [place], baseline)
        self.assertEqual(rows[0]["baselineNearby"], ["existing"])
        self.assertEqual(rows[0]["baselineMatches"], [])
        self.assertEqual(rows[0]["state"], "POTENTIAL_MATCH")


if __name__ == "__main__":
    unittest.main()
