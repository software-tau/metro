// The script of the HTML report, which HtmlResources writes inside each one: the filters, the sort, the rows on demand
// of the large tables, the tooltip of the map and the state in the address. The report is complete without it, so it adds
// every control that it needs. The names come from the code measured: they are only read and written as text.
(() => {
  'use strict';

  const texts = JSON.parse(document.getElementById('report-texts').textContent);
  // The rows of a table in the document at first, and those added each time that the end is near
  const CHUNK = 200;
  const collator = new Intl.Collator(document.documentElement.lang, {numeric: true, sensitivity: 'base'});

  const create = (tag, properties = {}, ...children) => {
    const element = Object.assign(document.createElement(tag), properties);
    element.append(...children);
    return element;
  };
  const count = number => String(number).replace(/\B(?=(\d{3})+$)/g, texts.group);
  const format = (text, ...values) => text.replace(/\{(\d)}/g, (_, index) => count(values[index]));

  // The number of a cell, from its text as the report writes it, or from its attribute when the text is not one; null
  // for a cell without a value
  const numberOf = cell => {
    const value = cell.dataset.value;
    if (value !== undefined) {
      return value === '' ? null : Number(value);
    }
    // what is after the marker and the word of a cell beyond a threshold
    const text = cell.lastChild ? cell.lastChild.textContent : '';
    const digits = text.split(texts.group).join('').replace(texts.decimal, '.').replace(/[^\d.-]/g, '');
    return digits === '' ? null : Number(digits);
  };
  // Lets a long name go on in the next line after a dot, and not in the middle of a word
  const breakNames = unit => unit.querySelectorAll('th').forEach(name => {
    const place = name.querySelector('a') || name;
    const parts = place.textContent.split(/(?<=\.)(?=[^.\s])/);
    if (parts.length > 1 && !place.firstElementChild) {
      place.replaceChildren(...parts.flatMap((part, index) => index ? [create('wbr'), part] : [part]));
    }
  });
  const compare = (a, b) => typeof a === 'number' ? a - b : collator.compare(a, b);

  // A table whose units are its rows or, in the Summary, each class with its methods
  class Table {
    constructor(section) {
      this.section = section;
      this.id = section.getAttribute('aria-labelledby');
      this.table = section.querySelector('table');
      this.box = section.querySelector('.scroll');
      this.details = section.querySelector('details');
      this.grouped = this.table.classList.contains('hot-spots');
      this.units = this.grouped ? [...this.table.tBodies] : [...this.table.tBodies[0].rows];
      this.order = this.units;
      this.shown = this.units;
      this.total = this.rowsIn(this.units);
      this.rows = this.total;
      this.sort = null;
      this.heads = [...this.table.tHead.rows[0].cells];
      this.first = this.heads.map(head => head.dataset.first
          || (head.classList.contains('num') || head.dataset.sort === 'number' ? 'desc' : 'asc'));
      this.heads.forEach(head => {
        head.classList.add('sortable');
        head.append(create('button', {type: 'button'}, ...head.childNodes));
      });
      this.table.tHead.addEventListener('click', event => {
        const head = event.target.closest('th');
        if (head) {
          this.toggle(head.cellIndex);
          state.save();
        }
      });
      this.count = section.querySelector('.count')
          || section.querySelector('h2').insertAdjacentElement('afterend', create('span', {className: 'count'}));
      this.none = create('p', {hidden: true}, texts.none);
      this.totals = create('span', {}, texts.totals);
      this.loaded = create('span');
      this.loadAll = create('button', {type: 'button', className: 'button'}, texts.loadAll);
      this.loadAll.addEventListener('click', () => this.load(this.shown.length));
      this.under = create('div', {className: 'under'}, this.loaded, this.loadAll, this.totals);
      this.box.after(this.none, this.under);
      this.box.addEventListener('scroll', () => {
        if (this.box.scrollTop + 3 * this.box.clientHeight > this.box.scrollHeight) {
          this.load(this.attached + CHUNK);
        }
      }, {passive: true});
      this.render();
    }

    // The rows that count: in the Summary, not a class that is only there for its methods
    rowsIn(units) {
      return this.grouped ? units.reduce((sum, unit) => sum
          + [...unit.rows].filter(row => row.dataset.severity !== undefined && !row.hidden).length, 0) : units.length;
    }

    // What the filter by name looks at: the whole name, with that of the class for a method of the Summary
    names() {
      const nameOf = row => row.querySelector('th').textContent;
      this.cachedNames ??= this.units.map(unit => this.grouped
          ? [...unit.rows].map((row, index) => (index ? nameOf(unit.rows[0]) + '.' : '') + nameOf(row))
          : [nameOf(unit)]).map(names => names.map(name => name.toLowerCase()));
      return this.cachedNames;
    }

    filter({text, show}) {
      const passes = severity => show === 'all' || (show === 'hot' ? severity !== undefined : severity === show);
      const wanted = text.toLowerCase();
      const names = wanted ? this.names() : null;
      const kept = new Set();
      let rows = 0;
      this.units.forEach((unit, index) => {
        if (!this.grouped) {
          if (passes(unit.dataset.severity) && (!wanted || names[index][0].includes(wanted))) {
            kept.add(unit);
          }
          return;
        }
        const found = [...unit.rows].map((row, place) => row.dataset.severity !== undefined
            && passes(row.dataset.severity) && (!wanted || names[index][place].includes(wanted)));
        const passed = found.filter(Boolean).length;
        rows += passed;
        if (passed) {
          kept.add(unit);
          // the class stays above its methods, whatever it is
          [...unit.rows].forEach((row, place) => row.hidden = place > 0 && !found[place]);
        }
      });
      this.rows = this.grouped ? rows : kept.size;
      this.kept = this.rows === this.total ? null : kept;
      this.render();
    }

    // The first click puts what matters first: the largest number, the lowest one of a metric where low is bad, or the
    // names from A to Z. The second one inverts it and the third one goes back to the first order
    toggle(column) {
      const first = this.first[column];
      const second = first === 'asc' ? 'desc' : 'asc';
      const current = this.sort && this.sort.column === column ? this.sort.direction : null;
      this.sortBy(current === second ? null : {column, direction: current === first ? second : first});
    }

    sortBy(sort) {
      this.sort = sort && this.heads[sort.column] ? sort : null;
      this.heads.forEach((head, index) => {
        if (this.sort && index === this.sort.column) {
          head.setAttribute('aria-sort', this.sort.direction === 'asc' ? 'ascending' : 'descending');
        } else {
          head.removeAttribute('aria-sort');
        }
      });
      if (this.sort) {
        const values = new Map(this.units.map(unit => [unit, this.valueOf(unit, this.sort.column)]));
        const sign = this.sort.direction === 'asc' ? 1 : -1;
        // the blanks are last in both directions; what is equal keeps the first order
        this.order = [...this.units].sort((a, b) => {
          const [x, y] = [values.get(a), values.get(b)];
          return x === null || y === null ? (x === null) - (y === null) : sign * compare(x, y);
        });
      } else {
        this.order = this.units;
      }
      this.render();
    }

    valueOf(unit, column) {
      const numeric = this.heads[column].classList.contains('num') || this.heads[column].dataset.sort === 'number';
      if (!numeric) {
        const row = this.grouped ? unit.rows[0] : unit;
        return row.cells[column].textContent || null;
      }
      if (!this.grouped) {
        return numberOf(unit.cells[column]);
      }
      // the worst of the class and its methods
      const values = [...unit.rows].map(row => numberOf(row.cells[column])).filter(value => value !== null);
      return values.length ? Math.max(...values) : null;
    }

    render() {
      this.shown = this.kept ? this.order.filter(unit => this.kept.has(unit)) : this.order;
      this.attached = 0;
      const parent = this.grouped ? this.table : this.table.tBodies[0];
      if (this.grouped) {
        [...this.table.tBodies].forEach(body => body.remove());
      } else {
        parent.replaceChildren();
      }
      if (!this.kept && this.grouped) {
        this.units.forEach(unit => [...unit.rows].forEach(row => row.hidden = false));
      }
      this.box.scrollTop = 0;
      this.load(CHUNK);
      const empty = this.shown.length === 0;
      this.box.hidden = empty;
      this.none.hidden = !empty;
      this.totals.hidden = empty || !this.kept || !this.table.tFoot;
      this.count.textContent = this.kept ? format(texts.rows, this.rows, this.total) : count(this.total);
    }

    // Puts the first rows in the document, up to a number of them
    load(wanted) {
      const end = Math.min(wanted, this.shown.length);
      if (end > this.attached) {
        const rows = document.createDocumentFragment();
        for (let i = this.attached; i < end; i++) {
          breakNames(this.shown[i]);
          rows.append(this.shown[i]);
        }
        (this.grouped ? this.table : this.table.tBodies[0]).append(rows);
        this.attached = end;
      }
      const more = this.attached < this.shown.length;
      this.loaded.textContent = more
          ? format(texts.loaded, this.rowsIn(this.shown.slice(0, this.attached)), this.rows) : '';
      this.loaded.hidden = this.loadAll.hidden = !more;
    }

    // Puts a row in view, whatever hides it: false when a filter does
    reveal(row) {
      const place = this.shown.indexOf(this.grouped ? row.parentNode : row);
      if (place < 0) {
        return false;
      }
      if (this.details) {
        this.details.open = true;
      }
      this.load(place + CHUNK);
      return true;
    }
  }

  const tables = [];
  const filter = {text: '', show: 'all'};
  const input = create('input', {type: 'search', autocomplete: 'off', placeholder: texts.filter});
  input.setAttribute('aria-label', texts.filter);
  // A phone has no room for the label beside it
  const select = create('select', {ariaLabel: texts.show}, ...['all', 'hot', 'error', 'warning']
      .map(value => create('option', {value}, texts[value])));
  const reset = create('button', {type: 'button', className: 'button', hidden: true}, texts.reset);
  const status = create('output');
  const bar = document.getElementById('report-bar');
  const map = document.querySelector('.drawing svg');

  const applyFilter = () => {
    input.value = filter.text;
    select.value = filter.show;
    const text = filter.text.trim();
    const active = text !== '' || filter.show !== 'all';
    tables.forEach(table => table.filter({text, show: filter.show}));
    if (map) {
      const wanted = text.toLowerCase();
      map.querySelectorAll('.package > :is(a, g)').forEach(cell => cell.classList.toggle('off', active
          && !((!wanted || tipOf(cell).split('\n')[0].toLowerCase().includes(wanted))
              && (filter.show === 'all' || (filter.show === 'hot' ? cell.classList.contains('error')
                  || cell.classList.contains('warning') : cell.classList.contains(filter.show))))));
    }
    // the hot spots are in the Summary and in the table of their level: each element counts once
    const levels = tables.filter(table => !table.grouped);
    const sum = key => (levels.length ? levels : tables).reduce((all, table) => all + table[key], 0);
    status.textContent = active ? format(texts.rows, sum('rows'), sum('total')) : '';
    reset.hidden = !active;
    document.body.classList.toggle('filtered', active);
  };

  // The text of a rectangle of the map, which the browser shows after a while: the tooltip takes its place
  const tipOf = cell => {
    const title = cell.querySelector(':scope > title');
    if (title) {
      cell.dataset.tip = title.textContent;
      title.remove();
    }
    return cell.dataset.tip || '';
  };

  // Goes to a part or to a row, which may not be in the document yet
  const go = id => {
    // below the bar, which has more lines in a narrow window and with a filter
    document.documentElement.style.scrollPaddingTop = bar.offsetHeight + 16 + 'px';
    const [table, row] = rows.get(id) || [];
    const target = row || document.getElementById(id);
    if (!target) {
      return;
    }
    document.querySelectorAll('.target').forEach(marked => marked.classList.remove('target'));
    if (row) {
      if (!table.reveal(row)) {
        // whoever follows a link to a row wants to see it
        Object.assign(filter, {text: '', show: 'all'});
        applyFilter();
        table.reveal(row);
      }
      row.classList.add('target');
      const name = row.querySelector('th');
      name.tabIndex = -1;
      table.box.scrollTop += row.getBoundingClientRect().top - table.box.getBoundingClientRect().top
          - table.box.clientHeight / 2;
      table.box.scrollIntoView({block: 'nearest'});
      name.focus({preventScroll: true});
    } else {
      const details = target.closest('details');
      if (details) {
        details.open = true;
      }
      target.scrollIntoView();
    }
  };

  // The filters, the sorts, the closed levels and the place, after the # of the address
  const state = {
    at: '',
    timer: 0,
    text() {
      const parameters = new URLSearchParams();
      if (filter.text.trim()) {
        parameters.set('q', filter.text.trim());
      }
      if (filter.show !== 'all') {
        parameters.set('show', filter.show);
      }
      tables.forEach(table => {
        if (table.sort) {
          parameters.append('sort', [table.id, table.sort.column, table.sort.direction].join('.'));
        }
        if (table.details && !table.details.open) {
          parameters.append('closed', table.id);
        }
      });
      if (this.at) {
        parameters.set('at', this.at);
      }
      return '#' + parameters;
    },
    // Not at every key: a browser limits how often the address changes
    save() {
      clearTimeout(this.timer);
      this.timer = setTimeout(() => this.write('replaceState'), 250);
    },
    write(how, text = this.text()) {
      clearTimeout(this.timer);
      try {
        // with a state, which an address that somebody writes does not have
        history[how]({}, '', text);
      } catch {
        // a page inside another one may not be allowed to change its address: the report works the same
      }
    },
    read() {
      const hash = location.hash.slice(1);
      if (hash && !hash.includes('=')) {
        // the plain link to a part
        this.at = decodeURIComponent(hash);
        return;
      }
      const parameters = new URLSearchParams(hash);
      filter.text = parameters.get('q') || '';
      filter.show = ['hot', 'error', 'warning'].includes(parameters.get('show')) ? parameters.get('show') : 'all';
      const sorts = new Map(parameters.getAll('sort').map(sort => sort.split('.'))
          .map(([id, column, direction]) => [id, {column: Number(column), direction}]));
      tables.forEach(table => {
        const sort = sorts.get(table.id) || null;
        if (JSON.stringify(sort) !== JSON.stringify(table.sort)) {
          table.sortBy(sort);
        }
        if (table.details) {
          table.details.open = !parameters.getAll('closed').includes(table.id);
        }
      });
      this.at = parameters.get('at') || '';
      applyFilter();
    },
  };

  const judged = document.querySelector('[data-severity]') !== null;
  // The rows that a link goes to, before the tables take most of them out of the document
  const rows = new Map();
  document.querySelectorAll('.hot-spots, .values').forEach(({parentNode}) => {
    const section = parentNode.closest('section');
    const ids = [...section.querySelectorAll('tr[id]')];
    const table = new Table(section);
    tables.push(table);
    ids.forEach(row => rows.set(row.id, [table, row]));
  });

  if (tables.length) {
    const filters = create('div', {className: 'filters'}, input);
    filters.setAttribute('role', 'search');
    if (judged) {
      filters.append(create('label', {}, create('span', {}, texts.show), select));
    }
    filters.append(reset, status);
    bar.prepend(filters);
    input.addEventListener('input', () => {
      filter.text = input.value;
      applyFilter();
      state.save();
    });
    select.addEventListener('change', () => {
      filter.show = select.value;
      applyFilter();
      state.save();
    });
    reset.addEventListener('click', () => {
      Object.assign(filter, {text: '', show: 'all'});
      applyFilter();
      state.save();
      input.focus();
    });
    tables.forEach(table => table.details?.addEventListener('toggle', () => state.save()));
  }

  document.addEventListener('click', event => {
    const link = event.target.closest('a[href]');
    if (link && !event.ctrlKey && !event.metaKey && !event.shiftKey) {
      event.preventDefault();
      state.at = link.getAttribute('href').slice(1);
      // a step of its own, so that Back returns to where the link was
      state.write('pushState');
      go(state.at);
    }
  });
  window.addEventListener('popstate', event => {
    state.read();
    if (!event.state && state.at) {
      go(state.at);   // an address that somebody has just written
    }
  });

  // On paper, every row that passes the filters
  let before = [];
  window.addEventListener('beforeprint', () => {
    before = tables.map(table => table.attached);
    tables.forEach(table => table.load(table.shown.length));
  });
  window.addEventListener('afterprint', () => tables.forEach((table, index) => {
    if (table.attached > before[index]) {
      table.render();
    }
  }));

  if (map) {
    const tooltip = create('div', {className: 'tooltip', hidden: true});
    tooltip.setAttribute('aria-hidden', 'true');
    document.body.append(tooltip);
    map.addEventListener('pointermove', event => {
      const cell = event.target.closest('a, g');
      tooltip.hidden = !cell;
      if (cell) {
        tooltip.textContent = tipOf(cell);
        const {width, height} = tooltip.getBoundingClientRect();
        const [x, y] = [event.clientX + 14, event.clientY + 14];
        tooltip.style.left = Math.max(8, Math.min(x, innerWidth - width - 8)) + 'px';
        tooltip.style.top = (y + height > innerHeight ? Math.max(8, event.clientY - height - 10) : y) + 'px';
      }
    });
    map.addEventListener('pointerleave', () => tooltip.hidden = true);
  }

  state.read();
  if (state.at) {
    go(state.at);
  }
  state.write('replaceState', location.href);
})();
