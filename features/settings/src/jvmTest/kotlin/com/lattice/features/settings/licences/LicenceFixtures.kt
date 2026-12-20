package com.lattice.features.settings.licences

/** A small export in the plugin's shape (#134): two licences with text, one terms link, one id with no entry. */
internal val LICENCES_JSON = """
{
  "libraries": [
    {"uniqueId": "b:zeta", "artifactVersion": "2.0", "name": "zeta", "website": "https://zeta.example", "licenses": ["Apache-2.0"], "funding": []},
    {"uniqueId": "a:alpha", "artifactVersion": "1.0", "name": "Alpha", "licenses": ["TERMS", "Apache-2.0"], "developers": [{"name": "Someone"}]},
    {"uniqueId": "c:orphan", "name": "Orphan", "licenses": ["UNKNOWN"]}
  ],
  "licenses": {
    "Apache-2.0": {"name": "Apache 2.0", "url": "https://apache.example", "content": "APACHE TEXT", "hash": "Apache-2.0"},
    "TERMS": {"name": "Some Terms", "url": "https://terms.example"}
  }
}
""".trimIndent()
