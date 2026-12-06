'use strict';
const byId = id => document.getElementById(id);
const dateKey = date => [date.getFullYear(), date.getMonth() + 1, date.getDate()].join('-');
const colours = ['#6c8a63', '#bb784d', '#64819b', '#996c88', '#958146'];
let today = dateKey(new Date());
let example = localStorage.getItem('today.mode') !== 'household';
let filter = '';
let kind;
function storageKey() { return example ? 'today.example.' + today : 'today.household'; }
function readItems() {
    const saved = localStorage.getItem(storageKey());
    if (saved) return JSON.parse(saved);
    if (!example) return [];
    return [
        ['event', '09:00', 'Weekly food shop', 'Family'],
        ['event', '15:30', 'Swimming', 'Jeni'],
        ['event', '18:00', 'Dinner together', 'Family'],
        ['task', '', 'Plan meals for the week', 'Jeni'],
        ['task', '', 'Put the bins out', 'Alex'],
        ['task', '', 'Write the shopping list', 'Family']
    ].map(([type, time, title, person], index) => ({ id: String(index), type, time, title, person, date: today, done: false }));
}
let items = readItems();
function save() { localStorage.setItem(storageKey(), JSON.stringify(items)); }
function element(tag, className, value) {
    const node = document.createElement(tag);
    node.className = className;
    if (value !== undefined) node.textContent = value;
    return node;
}
function render() {
    const people = [...new Set(['Family', 'Jeni', 'Alex', ...items.map(item => item.person)])];
    const peopleBar = byId('people');
    peopleBar.textContent = '';
    byId('members').textContent = '';
    for (const [index, person] of ['', ...people].entries()) {
        const button = element('button', '', person || 'Everyone');
        if (person) {
            const dot = element('span', 'dot');
            dot.style.backgroundColor = colours[(index - 1) % colours.length];
            button.prepend(dot);
            byId('members').append(element('option', '', person));
        }
        button.setAttribute('aria-pressed', String(person === filter));
        button.onclick = () => { filter = person; render(); };
        peopleBar.append(button);
    }
    for (const type of ['event', 'task']) {
        const list = byId(type === 'event' ? 'events' : 'tasks');
        list.textContent = '';
        const rows = items.filter(item => item.type === type && (!filter || item.person === filter) &&
            (type === 'task' || item.date === today));
        if (type === 'event') rows.sort((a, b) => a.time.localeCompare(b.time));
        for (const item of rows) {
            const row = element('div', 'row' + (item.done ? ' done' : ''));
            if (type === 'event') row.append(element('time', 'time', item.time));
            else {
                const check = element('input', 'task');
                check.type = 'checkbox';
                check.checked = item.done;
                check.setAttribute('aria-label', item.title);
                check.onchange = () => { item.done = check.checked; save(); render(); };
                row.append(check);
            }
            const detail = element('div', 'details');
            detail.style.setProperty('--person', colours[people.indexOf(item.person) % colours.length]);
            detail.append(element('div', 'name', item.title), element('div', 'owner', item.person));
            row.append(detail);
            list.append(row);
        }
        if (!rows.length) list.append(element('p', 'empty', type === 'event' ? 'No events scheduled for today.' : 'No tasks on this list.'));
    }
    byId('mode').textContent = example ? 'Use my household' : 'View example';
    byId('source').textContent = example ? 'Example day · sample events and tasks' : 'Household events and tasks are saved on this tablet.';
}
function tick() {
    const now = new Date();
    if (today !== dateKey(now)) { today = dateKey(now); items = readItems(); render(); }
    byId('date').textContent = now.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' });
    byId('clock').textContent = now.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
}
byId('mode').onclick = () => {
    example = !example;
    localStorage.setItem('today.mode', example ? 'example' : 'household');
    filter = '';
    items = readItems();
    render();
};
document.querySelectorAll('[data-add]').forEach(button => button.onclick = () => {
    kind = button.dataset.add;
    byId('form').reset();
    byId('heading').textContent = kind === 'task' ? 'Add a task' : 'Add an event';
    byId('person').value = filter || 'Family';
    byId('timing').hidden = kind === 'task';
    byId('when').required = kind === 'event';
    byId('when').value = '12:00';
    byId('editor').showModal();
});
byId('cancel').onclick = () => byId('editor').close();
byId('form').onsubmit = event => {
    event.preventDefault();
    const title = byId('title').value.trim();
    const person = byId('person').value.trim();
    if (!title || !person) return;
    items.push({ id: String(Date.now()), type: kind, title, person, time: byId('when').value, date: today, done: false });
    save();
    byId('editor').close();
    render();
};
render();
tick();
setInterval(tick, 15000);
