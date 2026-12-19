#!/usr/bin/env python3
"""merge.py BASE.osm FIXTURE.osm OUT.osm: the base extract with the fixture's nodes before its ways and its ways and
relations after, as one OSM XML file the exporter reads in a single pass (nodes must come before the ways using them)."""
import sys
import xml.etree.ElementTree as ET


def main(base, fixture, out):
    tree = ET.parse(base)
    root = tree.getroot()
    extra = ET.parse(fixture).getroot()
    first_way = next(i for i, e in enumerate(root) if e.tag in ("way", "relation"))
    for k, node in enumerate(e for e in extra if e.tag == "node"):
        root.insert(first_way + k, node)
    for e in extra:
        if e.tag in ("way", "relation"):
            root.append(e)
    tree.write(out, encoding="utf-8", xml_declaration=True)


if __name__ == "__main__":
    main(*sys.argv[1:4])
