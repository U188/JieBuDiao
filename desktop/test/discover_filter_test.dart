import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:jiebudiao_desktop/core/app_controller.dart';
import 'package:jiebudiao_desktop/core/models.dart';

void main() {
  const rows = [
    FilterRow(type: 'genre', name: '类型', selectType: 1, items: []),
    FilterRow(type: 'area', name: '地区', selectType: 1, items: []),
    FilterRow(type: 'year', name: '年份', selectType: 2, items: []),
    FilterRow(type: 'status', name: '状态', items: []),
  ];

  test(
    'selectType accepts numeric and string forms; absent defaults to single',
    () {
      expect(AppControllerDiscoverExt.filterSelectType(1), 1);
      expect(AppControllerDiscoverExt.filterSelectType('1'), 1);
      expect(AppControllerDiscoverExt.filterSelectType(2), 2);
      expect(AppControllerDiscoverExt.filterSelectType('2'), 2);
      expect(AppControllerDiscoverExt.filterSelectType('multi'), 1);
      expect(AppControllerDiscoverExt.filterSelectType('MULTI'), 1);
      expect(AppControllerDiscoverExt.filterSelectType(' Multi '), 1);
      expect(AppControllerDiscoverExt.filterSelectType('single'), 2);
      expect(AppControllerDiscoverExt.filterSelectType('SINGLE'), 2);
      expect(AppControllerDiscoverExt.filterSelectType('unknown'), 2);
      expect(AppControllerDiscoverExt.filterSelectType(null), 2);
    },
  );

  test('multi rows toggle IDs while single and default rows replace', () {
    var selected = AppControllerDiscoverExt.updateFilterSelection(
      current: const {},
      rows: rows,
      rowType: 'area',
      optionId: 'north',
    );
    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'area',
      optionId: 'south',
    );
    expect(selected['area'], {'north', 'south'});
    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'area',
      optionId: 'north',
    );
    expect(selected['area'], {'south'});

    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'year',
      optionId: '2025',
    );
    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'year',
      optionId: '2024',
    );
    expect(selected['year'], {'2024'});
    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'status',
      optionId: 'done',
    );
    selected = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'status',
      optionId: 'ongoing',
    );
    expect(selected['status'], {'ongoing'});
  });

  test(
    'multi-row All clears the row and removing the last value removes it',
    () {
      var selected = AppControllerDiscoverExt.updateFilterSelection(
        current: const {
          'area': {'north', 'south'},
          'year': {'2025'},
        },
        rows: rows,
        rowType: 'area',
        optionId: 'north',
      );
      expect(selected['area'], {'south'});

      selected = AppControllerDiscoverExt.updateFilterSelection(
        current: selected,
        rows: rows,
        rowType: 'area',
        optionId: 'south',
      );
      expect(selected.containsKey('area'), isFalse);
      expect(selected['year'], {'2025'});

      selected = AppControllerDiscoverExt.updateFilterSelection(
        current: selected,
        rows: rows,
        rowType: 'area',
        optionId: 'north',
      );
      selected = AppControllerDiscoverExt.updateFilterSelection(
        current: selected,
        rows: rows,
        rowType: 'area',
        optionId: '',
      );
      expect(selected.containsKey('area'), isFalse);
      expect(selected['year'], {'2025'});
    },
  );

  test('genre is always single, clears other dimensions; All and reset clear selection', () {
    final selected = AppControllerDiscoverExt.updateFilterSelection(
      current: const {
        'area': {'north'},
        'year': {'2025'},
      },
      rows: rows,
      rowType: 'genre',
      optionId: 'drama',
    );
    expect(selected, {
      'genre': {'drama'},
    });
    final cleared = AppControllerDiscoverExt.updateFilterSelection(
      current: selected,
      rows: rows,
      rowType: 'genre',
      optionId: '',
    );
    expect(cleared, isEmpty);
    expect(AppControllerDiscoverExt.resetFilterSelection(), isEmpty);
  });

  test(
    'request IDs are nonempty, deduplicated, stable sorted, and flattened',
    () {
      expect(
        AppControllerDiscoverExt.flattenFilterIds({
          'a': {'z', '', 'b'},
          'b': {'a', 'b'},
        }),
        ['a', 'b', 'z'],
      );
      expect(
        AppControllerDiscoverExt.flattenFilterIds({
          'area': {'north', 'south'},
          'genre': {'drama'},
        }),
        ['drama', 'north', 'south'],
      );
    },
  );

  test(
    'stale filter query cannot overwrite latest response or loading state',
    () async {
      final requests = <Completer<dynamic>>[];
      final controller = AppController(
        initializePlayers: false,
        discoverFilterInvoker: (method, params) {
          final completer = Completer<dynamic>();
          requests.add(completer);
          return completer.future;
        },
      );
      addTearDown(controller.dispose);
      controller.filterPluginId = 'plugin';
      controller.filterHasMore = true;

      final oldRequest = controller.queryFilteredItems(loadMore: false);
      controller.selectedFilters = {
        'genre': {'new'},
      };
      final newRequest = controller.queryFilteredItems(loadMore: false);
      expect(requests, hasLength(2));

      requests[0].complete({
        'items': [
          {'id': 'old', 'title': 'old'},
        ],
        'nextOffset': 99,
        'sessionId': 'old-session',
        'hasMore': false,
      });
      await oldRequest;
      expect(controller.loadingFilter, isTrue);

      requests[1].complete({
        'items': [
          {'id': 'new', 'title': 'new'},
        ],
        'nextOffset': 12,
        'sessionId': 'new-session',
        'hasMore': true,
      });
      await newRequest;
      expect(controller.filterItems.map((item) => item.id), ['new']);
      expect(controller.filterOffset, 12);
      expect(controller.filterSessionId, 'new-session');
      expect(controller.loadingFilter, isFalse);
    },
  );

  test('new first page invalidates pending load-more response', () async {
    final requests = <Completer<dynamic>>[];
    final controller = AppController(
      initializePlayers: false,
      discoverFilterInvoker: (method, params) {
        final completer = Completer<dynamic>();
        requests.add(completer);
        return completer.future;
      },
    );
    addTearDown(controller.dispose);
    controller.filterPluginId = 'plugin';
    controller.filterItems = [
      MediaItem(id: 'first', pluginId: 'plugin', title: 'first', cover: ''),
    ];
    controller.filterOffset = 12;
    controller.filterSessionId = 'old-session';
    controller.filterHasMore = true;

    final loadMore = controller.queryFilteredItems(loadMore: true);
    controller.selectedFilters = {
      'year': {'2025'},
    };
    final firstPage = controller.queryFilteredItems(loadMore: false);

    requests[0].complete({
      'items': [
        {'id': 'stale-more', 'title': 'stale more'},
      ],
      'nextOffset': 24,
      'sessionId': 'stale-session',
      'hasMore': true,
    });
    await loadMore;
    expect(controller.loadingFilter, isTrue);

    requests[1].complete({
      'items': [
        {'id': 'fresh', 'title': 'fresh'},
      ],
      'nextOffset': 1,
      'sessionId': 'fresh-session',
      'hasMore': false,
    });
    await firstPage;
    expect(controller.filterItems.map((item) => item.id), ['fresh']);
    expect(controller.filterOffset, 1);
    expect(controller.filterSessionId, 'fresh-session');
    expect(controller.loadingFilter, isFalse);
  });

  test('stale filter panel cannot replace reset rows or query', () async {
    final panels = <Completer<dynamic>>[];
    final categories = <Completer<dynamic>>[];
    final controller = AppController(
      initializePlayers: false,
      discoverFilterInvoker: (method, params) {
        final completer = Completer<dynamic>();
        (method == 'plugin.filter_panel' ? panels : categories).add(completer);
        return completer.future;
      },
    );
    addTearDown(controller.dispose);
    controller.filterPluginId = 'plugin';

    final oldPanel = controller.selectFilterOption('genre', 'old-genre');
    final newPanel = controller.resetAllFilters();
    panels[1].complete({
      'rows': [
        {'type': 'year', 'name': '年份', 'selectType': 'single', 'items': []},
      ],
    });
    await Future<void>.delayed(Duration.zero);
    expect(categories, hasLength(1));
    categories[0].complete({
      'items': [
        {'id': 'new', 'title': 'new'},
      ],
      'nextOffset': 1,
      'hasMore': false,
    });
    await newPanel;

    panels[0].complete({
      'rows': [
        {'type': 'area', 'name': '地区', 'selectType': 'multi', 'items': []},
      ],
    });
    await oldPanel;
    expect(controller.filterRows.map((row) => row.type), ['year']);
    expect(controller.selectedFilters, isEmpty);
    expect(controller.filterItems.map((item) => item.id), ['new']);
    expect(controller.loadingFilter, isFalse);
  });

  for (final reset in [false, true]) {
    test(
      '${reset ? 'reset' : 'genre change'} hides old rows and ignores stale taps while loading panel',
      () async {
        final panel = Completer<dynamic>();
        final queries = <Map<String, dynamic>>[];
        final controller = AppController(
          initializePlayers: false,
          discoverFilterInvoker: (method, params) async {
            if (method == 'plugin.filter_panel') return panel.future;
            queries.add(params);
            return {'items': [], 'hasMore': false};
          },
        );
        addTearDown(controller.dispose);
        controller.filterPluginId = 'plugin';
        controller.filterRows = const [
          FilterRow(
            type: 'genre',
            name: '类型',
            items: [FilterOption(id: 'drama', name: '剧集')],
          ),
          FilterRow(
            type: 'area',
            name: '地区',
            selectType: 1,
            items: [FilterOption(id: 'old-area', name: '旧地区')],
          ),
        ];
        controller.selectedFilters = {
          'area': {'old-area'},
        };

        final load = reset
            ? controller.resetAllFilters()
            : controller.selectFilterOption('genre', 'drama');
        expect(controller.loadingFilter, isTrue);
        expect(controller.filterRows, isEmpty);
        await controller.selectFilterOption('area', 'old-area');
        await controller.selectFilterOption('genre', 'old-genre');
        expect(controller.selectedFilterIds, reset ? [] : ['drama']);
        expect(queries, isEmpty);

        panel.complete({
          'rows': [
            {
              'type': 'genre',
              'name': '类型',
              'items': [
                {'id': 'drama', 'name': '剧集'},
              ],
            },
            {
              'type': 'area',
              'name': '地区',
              'items': [
                {'id': 'new-area', 'name': '新地区'},
              ],
            },
          ],
        });
        await load;
        expect(queries, hasLength(1));
        expect(queries.single['filters'], reset ? [] : ['drama']);
        expect(controller.filterRows.last.items.single.id, 'new-area');
        expect(controller.loadingFilter, isFalse);
      },
    );
  }

  test(
    'panel response prunes absent types and invalid option IDs before query',
    () async {
      final panel = Completer<dynamic>();
      final queries = <Map<String, dynamic>>[];
      final controller = AppController(
        initializePlayers: false,
        discoverFilterInvoker: (method, params) async {
          if (method == 'plugin.filter_panel') return panel.future;
          queries.add(params);
          return {'items': [], 'hasMore': false};
        },
      );
      addTearDown(controller.dispose);
      controller.filterPluginId = 'plugin';

      final load = controller.selectFilterOption('genre', 'drama');
      controller.selectedFilters = {
        'genre': {'drama', 'invalid-genre'},
        'area': {'north', 'old-area', ''},
        'year': {'old-year'},
        'removed-type': {'north'},
      };
      panel.complete({
        'rows': [
          {
            'type': 'genre',
            'name': '类型',
            'items': [
              {'id': 'drama', 'name': '剧集'},
            ],
          },
          {
            'type': 'area',
            'name': '地区',
            'selectType': 'multi',
            'items': [
              {'id': 'north', 'name': '北方'},
            ],
          },
          {'type': 'year', 'name': '年份', 'items': []},
        ],
      });
      await load;
      expect(controller.selectedFilters, {
        'genre': {'drama'},
        'area': {'north'},
      });
      expect(queries.single['filters'], ['drama', 'north']);
    },
  );

  test('string multi panel rows toggle multiple selected values', () async {
    final requests =
        <
          ({
            String method,
            Map<String, dynamic> params,
            Completer<dynamic> result,
          })
        >[];
    final controller = AppController(
      initializePlayers: false,
      discoverFilterInvoker: (method, params) {
        final result = Completer<dynamic>();
        requests.add((method: method, params: params, result: result));
        return result.future;
      },
    );
    addTearDown(controller.dispose);
    controller.filterPluginId = 'plugin';

    final load = controller.selectFilterOption('genre', 'drama');
    requests[0].result.complete({
      'rows': [
        {'type': 'area', 'name': '地区', 'selectType': 'MuLtI', 'items': []},
      ],
    });
    await Future<void>.delayed(Duration.zero);
    requests[1].result.complete({'items': [], 'hasMore': false});
    await load;

    expect(controller.filterRows.single.selectType, 1);
    controller.selectedFilters = {};
    final first = controller.selectFilterOption('area', 'north');
    requests[2].result.complete({'items': [], 'hasMore': false});
    await first;
    final second = controller.selectFilterOption('area', 'south');
    requests[3].result.complete({'items': [], 'hasMore': false});
    await second;
    expect(controller.selectedFilters['area'], {'north', 'south'});
    expect(requests[3].params['filters'], ['north', 'south']);
  });
}
