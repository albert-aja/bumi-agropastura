import 'dart:convert';

import '../../core/theme/app_colors.dart';

/// Shown on the map and in the style, as the data licence requires.
const mapPackAttribution = '© OpenStreetMap contributors';

/// A street map drawn only from files on this phone, using the Protomaps basemap layers.
String offlineMapStyle({
  required String packPath,
  required String glyphDir,
  required AppColors colors,
  required String lang,
}) {
  Map<String, Object> layer(String id, String type, Map<String, Object> paint, [Map<String, Object>? extra]) => {
    'id': id,
    'type': type,
    'source': 'pack',
    'source-layer': id,
    'paint': paint,
    ...?extra,
  };
  // several pack layers mix areas with lines and points, and a filled line is a false shape
  const area = [
    '==',
    ['geometry-type'],
    'Polygon',
  ];
  List<Object> kinds(List<String> of) => [
    'in',
    ['get', 'kind'],
    ['literal', of],
  ];

  return jsonEncode({
    'version': 8,
    'glyphs': 'file://$glyphDir/{fontstack}/{range}.pbf',
    'sources': {
      'pack': {
        'type': 'vector',
        'url': 'pmtiles://file://$packPath',
        'attribution': '<a href="https://www.openstreetmap.org/copyright">$mapPackAttribution</a>',
      },
    },
    'layers': [
      {
        'id': 'background',
        'type': 'background',
        'paint': {'background-color': AppColors.hex(colors.mapBackground)},
      },
      layer('earth', 'fill', {'fill-color': AppColors.hex(colors.mapBackground)}, {'filter': area}),
      layer('landuse', 'fill', {'fill-color': AppColors.hex(colors.sage), 'fill-opacity': 0.15}, {'filter': area}),
      layer('water', 'fill', {'fill-color': AppColors.hex(colors.water), 'fill-opacity': 0.5}, {'filter': area}),
      layer(
        'waterways',
        'line',
        {'line-color': AppColors.hex(colors.water), 'line-width': 1.5},
        {
          'source-layer': 'water',
          'filter': [
            'all',
            [
              '==',
              ['geometry-type'],
              'LineString',
            ],
            kinds(['river', 'stream']),
          ],
        },
      ),
      layer('roads', 'line', {
        'line-color': AppColors.hex(colors.muted),
        'line-width': [
          'match',
          ['get', 'kind'],
          'highway',
          3,
          'major_road',
          2.5,
          1,
        ],
      }),
      layer(
        'buildings',
        'fill',
        {'fill-color': AppColors.hex(colors.borderStrong)},
        {
          'filter': [
            'all',
            area,
            kinds(['building', 'building_part']),
          ],
        },
      ),
      layer(
        'places',
        'symbol',
        {
          'text-color': AppColors.hex(colors.text),
          'text-halo-color': AppColors.hex(colors.card),
          'text-halo-width': 1.5,
        },
        {
          'layout': {
            'text-field': [
              'coalesce',
              ['get', 'name:$lang'],
              ['get', 'name'],
            ],
            'text-font': ['Noto Sans Regular'],
            'text-size': 14,
          },
        },
      ),
    ],
  });
}
