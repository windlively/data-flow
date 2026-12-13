import { describe, expect, it } from "vitest";
import { bracketPath, buildFilter, extractFieldPaths, mappingExpression, parseFilter, parseLookup, parseMapping, parseSelect, pathFromBrackets, selectSql } from './node-config';

describe('node-config', () => {
    it('converts between dotted and bracket paths', () => {
        expect(bracketPath('bookInfo.name')).toBe('[bookInfo][name]');
        expect(pathFromBrackets('[bookInfo][name]')).toBe('bookInfo.name');
        expect(pathFromBrackets('plain')).toBeNull();
    });

    it('round-trips mapping modes', () => {
        const copy = parseMapping('[bookInfo][name]');
        expect(copy.mode).toBe('copy');
        expect(mappingExpression({ ...copy, source: 'bookInfo.name' })).toBe('[bookInfo][name]');

        expect(mappingExpression(parseMapping('new java.util.Date()'))).toBe('new java.util.Date()');

        const date = parseMapping("#formatDate([paid_time],'yyyy-MM-dd')");
        expect(date).toEqual(expect.objectContaining({ mode: 'date', source: 'paid_time', pattern: 'yyyy-MM-dd' }));
        expect(mappingExpression(date)).toBe("#formatDate([paid_time],'yyyy-MM-dd')");

        const math = parseMapping('[count] * [bookInfo][price]');
        expect(math).toEqual(expect.objectContaining({
            mode: 'math', left: 'count', operator: '*', right: 'bookInfo.price'
        }));
        expect(mappingExpression(math)).toBe('[count] * [bookInfo][price]');

        expect(mappingExpression(parseMapping("'PAID'"))).toBe("'PAID'");
        expect(mappingExpression(parseMapping('12.5'))).toBe('12.5');
        expect(mappingExpression(parseMapping('true'))).toBe('true');
        expect(parseMapping('[a] ? [b] : [c]').mode).toBe('custom');
    });

    it('escapes quotes in generated constants', () => {
        const expression = mappingExpression({ ...parseMapping(''), mode: 'constant', constantType: 'string', constant: "O'Reilly" });
        expect(expression).toBe("'O''Reilly'");
        expect(parseMapping(expression)).toEqual(expect.objectContaining({ mode: 'constant', constant: "O'Reilly" }));
    });

    it('parses a single filter condition', () => {
        const form = parseFilter('[amount] == 10');
        expect(form).toEqual({ logic: '&&', conditions: [{ field: 'amount', operator: '==', value: '10', valueType: 'number' }] });
        expect(buildFilter(form!)).toBe('[amount] == 10');
    });

    it('parses compound filters and null checks', () => {
        const form = parseFilter("[status] == 'PAID' && [bookInfo][name].contains('a')");
        expect(form?.conditions).toEqual([
            { field: 'status', operator: '==', value: 'PAID', valueType: 'string' },
            { field: 'bookInfo.name', operator: 'contains', value: 'a', valueType: 'string' }
        ]);
        expect(buildFilter(form!)).toBe("[status] == 'PAID' && [bookInfo][name].contains('a')");

        const nulls = parseFilter('[amount] == null || [note] != null');
        expect(nulls?.conditions.map(item => item.operator)).toEqual(['isNull', 'notNull']);
        expect(buildFilter(nulls!)).toBe('[amount] == null || [note] != null');

        expect(parseFilter('[paid] == false')?.conditions[0].valueType).toBe('boolean');
    });

    it('leaves complex filters to the advanced editor', () => {
        expect(parseFilter('([a] == 1)')).toBeNull();
        expect(parseFilter('[a] == 1 || [b] == 2 && [c] == 3')).toBeNull();
        expect(parseFilter('')).toEqual({ logic: '&&', conditions: [] });
    });

    it('round-trips simple select queries', () => {
        const sql = 'SELECT * FROM business_db.book_info WHERE id=${[book_id]}';
        const parsed = parseSelect(sql);
        expect(parsed).toEqual({ columns: '*', table: 'business_db.book_info', matchField: 'id', matchValue: 'book_id' });
        expect(selectSql(parsed!)).toBe('SELECT * FROM business_db.book_info WHERE id = ${[book_id]}');
        expect(parseSelect(selectSql(parsed!))).toEqual(parsed);
        expect(selectSql({ table: 't', columns: '', matchField: '', matchValue: '' })).toBe('SELECT * FROM t');
        expect(parseSelect('SELECT a, b FROM t')).toEqual({ columns: 'a, b', table: 't', matchField: '', matchValue: '' });
    });

    it('detects lookup modes', () => {
        expect(parseLookup({ name: 'ctx', sql: 'SELECT * FROM t WHERE id=${[id]}', data_source: 'master', type: 'map' }))
            .toEqual(expect.objectContaining({ mode: 'query', table: 't', matchValue: 'id', dataSource: 'master' }));
        expect(parseLookup({ name: 'ctx', expression: '[id]' }).mode).toBe('expression');
        expect(parseLookup({ name: 'ctx', sql: 'SELECT count(*) FROM t JOIN x ON t.id = x.id' }).mode).toBe('sql');
    });

    it('collects field suggestions from node config', () => {
        const node = { node_name: 'n', simple_convert: { a: '[bookInfo][name]' }, filter: '[amount] > 0' };
        expect(extractFieldPaths(node)).toEqual(['amount', 'bookInfo.name']);
    });
});
