"""Ordinary-car access decisions at the boundary with the pinned road builder."""
import unittest

import export


class CarConditions(unittest.TestCase):
    def reduce(self, direction="B", **values):
        tags = dict(highway="residential", **values)
        export.static_car_conditions(tags, direction)
        return tags

    def test_york_coach_limits(self):
        for key in ("vehicle:conditional", "vehicle:backward:conditional"):
            tags = self.reduce(**{key: "destination @ (occupancy > 16)", "coach:conditional": "no @ (occupancy > 16)"})
            self.assertNotIn(key, tags)
            self.assertIn("coach:conditional", tags)
            self.assertNotIn("oneway", tags)

    def test_conditional_permissions_cannot_grant_access(self):
        for level in ("private", "destination", "permit", "no"):
            tags = self.reduce(**{"motorcar": level, "motorcar:conditional": "yes @ (19:00-07:00)"})
            self.assertEqual(level, tags["motorcar"])
            self.assertNotIn("motorcar:conditional", tags)

    def test_a_car_lane_stays_open(self):
        for value in ("no|yes", "yes|no|no", "(no|yes)"):
            key = "access:lanes:forward:conditional"
            tags = self.reduce(**{key: value + " @ (Mo-Fr 07:00-19:00)"})
            self.assertNotIn(key, tags)
            self.assertNotIn("oneway", tags)
        key = "access:lanes:conditional"
        self.assertNotIn(key, self.reduce("F", **{key: "no|yes @ (Mo-Fr 07:00-19:00)", "oneway": "yes"}))
        self.assertIn(key, self.reduce(**{key: "no|yes @ (Mo-Fr 07:00-19:00)"}))

    def test_closed_direction_cannot_be_used(self):
        for side, remaining in (("forward", "-1"), ("backward", "yes")):
            key = f"motor_vehicle:{side}:conditional"
            tags = self.reduce(**{key: "no @ (07:00-10:00,16:00-19:00)"})
            self.assertEqual(remaining, tags["oneway"])
            self.assertNotIn(key, tags)
            # If the only permitted direction is restricted the builder must still exclude this way.
            self.assertIn(key, self.reduce("F" if side == "forward" else "R", **{key: "no @ (Mo)"}))

    def test_mixed_and_unrecognised_closures_stay_with_builder(self):
        for value in ("no @ (Mo-Fr)", "yes @ (Mo); no @ (Tu)", "yes @ (Mo);", "yes @ ",
                      "no @ (occupancy > 2)", "no @ (weight>2)", "no @ (occupancy > 16 OR Sa)",
                      "no @ (occupancy >= 5)", "no @ (weight<7.5)", "no @ (school holidays)"):
            self.assertIn("vehicle:conditional", self.reduce(**{"vehicle:conditional": value}), value)
        self.assertIn("access:lanes:conditional",
                      self.reduce("F", **{"access:lanes:conditional": "no|no @ (Mo)"}))

    def test_must_not_create_contraflow(self):
        key = "oneway:motor_vehicle:conditional"
        tags = self.reduce("F", **{key: "no @ (Mo-Fr)", "oneway": "yes"})
        self.assertEqual(tags["oneway"], "yes")
        self.assertNotIn(key, tags)
        self.assertIn(key, self.reduce("R", **{key: "yes @ (Mo-Fr)", "oneway": "-1"}))

    def test_no_change_to_ordinary_ways(self):
        self.assertEqual({"highway": "residential", "oneway": "-1"}, self.reduce("R", oneway="-1"))

    def test_unresolved_direction_cannot_block_the_opposite_side(self):
        for value in ("private @ (Mo-Fr)", "no @ (Mo); yes @ taxi", "destination"):
            tags = self.reduce(**{"motor_vehicle:backward:conditional": value})
            self.assertEqual(tags.get("oneway"), "yes")
        tags = self.reduce(**{"access:backward:conditional": "private @ (Mo)",
                              "vehicle:forward:conditional": "no @ (Tu)"})
        self.assertIn("access:backward:conditional", tags)
        self.assertIn("vehicle:forward:conditional", tags)

    def test_vehicle_class_limits(self):
        key = "access:conditional"
        for value in ("no @ (seats > 8)", "no @ (seats >= 16)", "destination @ weight>7.5", "delivery @ (height>5.5)"):
            self.assertNotIn(key, self.reduce(**{key: value}))
        for value in ("no @ (seats > 4)", "no @ (weight > 3.5)", "no @ (height>1.5)", "no @ (seats > 8 OR Mo)"):
            self.assertIn(key, self.reduce(**{key: value}))

    def test_lane_defaults_and_repeated_lists(self):
        key = "access:lanes:conditional"
        for value in ("no|| @ Mo-Fr", "no|yes @ no|yes @ (Mo-Fr 16:00-18:00)"):
            self.assertNotIn(key, self.reduce("F", **{key: value, "oneway": "yes"}))
        self.assertIn(key, self.reduce("F", **{key: "no| @ Mo-Fr", "access:lanes": "no|no"}))
        self.assertIn(key, self.reduce("F", **{key: "no|yes @ no|no @ Mo-Fr"}))
        self.assertIn(key, self.reduce("F", **{key: "no|no @ Mo-Fr"}))
