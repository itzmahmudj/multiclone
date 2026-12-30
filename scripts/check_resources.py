"""Validate resource parity and launcher entry points. Run from the project root."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path("app/src/main")
def strings(suffix):
    xml = ET.parse(root / f"res/values{suffix}/strings.xml")
    nodes = xml.findall("string")
    data = {n.attrib["name"]: n.text for n in nodes}
    assert len(data) == len(nodes) and all(data.values())
    return data

def quantities(suffix):
    xml = ET.parse(root / f"res/values{suffix}/strings.xml")
    nodes = xml.findall("plurals")
    result = {n.attrib["name"]: {item.attrib["quantity"]: item.text
              for item in n.findall("item")} for n in nodes}
    assert len(result) == len(nodes)
    return result

counts = quantities("-en")
assert counts == quantities("")
ru_counts = quantities("-ru")
assert counts.keys() == ru_counts.keys()
for name in counts:
    assert {"one", "other"} <= counts[name].keys()
    assert {"one", "few", "many", "other"} <= ru_counts[name].keys()
    pattern = r"%\d+\$[dfs]"
    tokens = sorted(re.findall(pattern, counts[name]["other"]))
    for label in [*counts[name].values(), *ru_counts[name].values()]:
        assert sorted(re.findall(pattern, label)) == tokens, name

en = strings("-en")
ru = strings("-ru")
assert strings("") == en and ru.keys() == en.keys()
for key in en:
    tokens = lambda value: sorted(re.findall(r"%\d+\$[dfs]", value))
    assert tokens(en[key]) == tokens(ru[key]), key

for path in (root / "java").rglob("*.kt"):
    content = path.read_text(encoding="utf-8")
    assert not re.search("[А-Яа-яЁё]", content), path
    assert not re.search(r'(?:\bText|\bTitle|\bTech|\bNote|\bAction|\bToggle|\bnotice|\bsetContentTitle)\("', content), path

a = "{http://schemas.android.com/apk/res/android}"
application = ET.parse(root / "AndroidManifest.xml").find("application")
aliases = application.findall("activity-alias")
assert len(aliases) == 7
assert len(set(e.get(a + "icon") for e in aliases)) == 7
assert sum(e.get(a + "enabled") == "true" for e in aliases) == 1
for e in aliases:
    assert e.get(a+"targetActivity") == ".MainActivity"
    icon = e.get(a + "icon").split("/")[1]
    assert ET.parse(root / f"res/mipmap-anydpi/{icon}.xml").getroot().tag == "adaptive-icon"
print(f"Verified {len(ru)} strings and {len(counts)} plural groups in all three resources and {len(aliases)} launcher aliases")
