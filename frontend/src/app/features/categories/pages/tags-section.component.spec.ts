import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, buttonNamed, settle } from '../../../testing/helpers';
import { Tag } from '../data/tag.models';
import { TagsService } from '../data/tags.service';
import { TagDialogComponent } from '../components/tag-dialog.component';
import { TagsSectionComponent } from './tags-section.component';

const VACATION: Tag = { id: 'g1', name: 'Vacation', transactionCount: 3 };
const TRIP: Tag = { id: 'g2', name: 'Trip', transactionCount: 1 };

const page = (tags: readonly Tag[]) => ({
  content: [...tags],
  page: 0,
  size: 200,
  totalElements: tags.length,
  totalPages: 1,
});

describe('TagsSectionComponent (#96)', () => {
  const service = { list: vi.fn(), rename: vi.fn(), merge: vi.fn(), remove: vi.fn() };

  async function render(
    options: { tags?: readonly Tag[]; canWrite?: boolean } = {},
  ): Promise<ComponentFixture<TagsSectionComponent>> {
    for (const fn of Object.values(service)) fn.mockReset();
    service.list.mockReturnValue(of(page(options.tags ?? [VACATION, TRIP])));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: TagsService, useValue: service }],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(TagsSectionComponent);
    fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<TagsSectionComponent>): HTMLElement =>
    fixture.nativeElement;
  const text = (fixture: ComponentFixture<TagsSectionComponent>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');
  const labelled = (fixture: ComponentFixture<TagsSectionComponent>, label: string) => {
    const found = root(fixture).querySelector<HTMLButtonElement>(`[aria-label="${label}"]`);
    if (!found) {
      throw new Error(`no button labelled ${label}`);
    }
    return found;
  };
  const rowTitles = (fixture: ComponentFixture<TagsSectionComponent>): string[] =>
    Array.from(root(fixture).querySelectorAll('.row-title')).map(
      (title) => title.textContent?.trim() ?? '',
    );
  async function click(
    fixture: ComponentFixture<TagsSectionComponent>,
    button: HTMLButtonElement,
  ): Promise<void> {
    button.click();
    await settle(fixture);
  }

  it('lists each tag with how many transactions carry it, linking to them', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Vacation');
    expect(text(fixture)).toContain('3 transactions');
    expect(text(fixture)).toContain('1 transaction');
    const link = root(fixture).querySelector<HTMLAnchorElement>('a.row-sub');
    expect(link?.getAttribute('href')).toBe('/transactions?tagId=g1');
  });

  it('says there are none yet when the household has no tags', async () => {
    const fixture = await render({ tags: [] });

    expect(text(fixture)).toContain('No tags yet.');
    expect(root(fixture).querySelector('ul')).toBeNull();
  });

  it('gives a viewer the list and no write action', async () => {
    const fixture = await render({ canWrite: false });

    expect(text(fixture)).toContain('Vacation');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(0);
  });

  it('is not shown at all on a server older than tags', async () => {
    for (const fn of Object.values(service)) fn.mockReset();
    TestBed.resetTestingModule();
    service.list.mockReturnValue(throwError(() => apiError(404, 'request-rejected')));
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: TagsService, useValue: service }],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(TagsSectionComponent);
    await settle(fixture);

    expect(root(fixture).querySelector('section')).toBeNull();
  });

  it('renames a tag, trimmed, and says so', async () => {
    const fixture = await render();
    service.rename.mockReturnValue(of({ ...VACATION, name: 'Holiday' }));

    await click(fixture, labelled(fixture, 'Rename Vacation'));
    const input = root(fixture).querySelector<HTMLInputElement>('#tag-name')!;
    expect(input.value).toBe('Vacation');
    input.value = '  Holiday ';
    input.dispatchEvent(new Event('input'));
    await settle(fixture);
    await click(fixture, buttonNamed(root(fixture), /^\s*Save\s*$/));

    expect(service.rename).toHaveBeenCalledWith('g1', 'Holiday');
    expect(text(fixture)).toContain('Tag renamed.');
    expect(root(fixture).querySelector('dialog')).toBeNull();
    // The list takes the server's answer, in name order, without reading every tag again.
    expect(rowTitles(fixture)).toEqual(['Holiday', 'Trip']);
    expect(service.list).toHaveBeenCalledTimes(1);
  });

  it('keeps the list in name order after a rename moves a tag', async () => {
    const fixture = await render();
    service.rename.mockReturnValue(of({ ...VACATION, name: 'Abroad' }));

    await click(fixture, labelled(fixture, 'Rename Vacation'));
    const input = root(fixture).querySelector<HTMLInputElement>('#tag-name')!;
    input.value = 'Abroad';
    input.dispatchEvent(new Event('input'));
    await settle(fixture);
    await click(fixture, buttonNamed(root(fixture), /^\s*Save\s*$/));

    expect(rowTitles(fixture)).toEqual(['Abroad', 'Trip']);
  });

  it('judges a rename as the server does, after trimming', async () => {
    const fixture = await render();

    await click(fixture, labelled(fixture, 'Rename Vacation'));
    const dialog = fixture.debugElement.query(
      (element) => element.componentInstance instanceof TagDialogComponent,
    ).componentInstance as TagDialogComponent;
    dialog.name.setValue(' Holiday ');
    expect(dialog.name.errors).toBeNull();
    dialog.name.setValue('   ');
    expect(dialog.name.errors).toEqual({ required: true });
    dialog.name.setValue('x'.repeat(41));
    expect(dialog.name.hasError('maxlength')).toBe(true);
  });

  it('offers a merge when a rename lands on a name another tag has, and merges into it', async () => {
    const fixture = await render();
    // The server names the tag that has the name.
    service.rename.mockReturnValue(
      throwError(() => apiError(409, 'tag-name-taken', { tagId: 'g2' })),
    );
    service.merge.mockReturnValue(of({ ...TRIP, transactionCount: 4 }));

    await click(fixture, labelled(fixture, 'Rename Vacation'));
    const input = root(fixture).querySelector<HTMLInputElement>('#tag-name')!;
    input.value = 'trip';
    input.dispatchEvent(new Event('input'));
    await settle(fixture);
    await click(fixture, buttonNamed(root(fixture), /^\s*Save\s*$/));

    expect(text(fixture)).toContain('Another tag already has that name.');
    await click(fixture, buttonNamed(root(fixture), /Merge into Trip instead/));

    expect(root(fixture).querySelector<HTMLSelectElement>('#tag-merge-into')!.value).toBe('g2');
    // The collision is answered by the merge on screen, so it is not said twice.
    expect(text(fixture)).not.toContain('Another tag already has that name.');
    await click(fixture, buttonNamed(root(fixture), /^\s*Merge\s*$/));

    expect(service.merge).toHaveBeenCalledWith('g1', 'g2');
    expect(text(fixture)).toContain('Tags merged.');
    // The merged tag is gone and the other carries the count the server answered.
    expect(rowTitles(fixture)).toEqual(['Trip']);
    expect(text(fixture)).toContain('4 transactions');
    expect(service.list).toHaveBeenCalledTimes(1);
  });

  it('merges from Merge into…, and keeps the dialog open with the reason when refused', async () => {
    const fixture = await render();
    service.merge.mockReturnValue(throwError(() => apiError(422, 'tag-merge-self')));

    await click(fixture, labelled(fixture, 'Merge Vacation into another tag'));
    const into = root(fixture).querySelector<HTMLSelectElement>('#tag-merge-into')!;
    expect(Array.from(into.options).map((option) => option.textContent?.trim())).toEqual(['Trip']);
    await click(fixture, buttonNamed(root(fixture), /^\s*Merge\s*$/));

    expect(service.merge).toHaveBeenCalledWith('g1', 'g2');
    expect(root(fixture).querySelector('dialog')).not.toBeNull();
    expect(text(fixture)).toContain("A tag can't be merged into itself.");
  });

  it('offers no merge when there is only one tag', async () => {
    const fixture = await render({ tags: [VACATION] });

    expect(() => labelled(fixture, 'Merge Vacation into another tag')).toThrow();
  });

  it('asks before deleting, says no money moves, and deletes', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(of(undefined));

    await click(fixture, labelled(fixture, 'Delete Vacation'));
    expect(text(fixture)).toContain('Delete the tag Vacation?');
    expect(text(fixture)).toContain('It comes off 3 transactions. No money moves.');
    expect(service.remove).not.toHaveBeenCalled();

    await click(fixture, buttonNamed(root(fixture), /Delete tag/));
    expect(service.remove).toHaveBeenCalledWith('g1');
    expect(text(fixture)).toContain('Tag deleted. No money moved.');
    expect(rowTitles(fixture)).toEqual(['Trip']);
    expect(service.list).toHaveBeenCalledTimes(1);
  });

  it('says a tag on one transaction comes off 1 transaction, not 1 transactions', async () => {
    const fixture = await render();

    await click(fixture, labelled(fixture, 'Delete Trip'));

    expect(text(fixture)).toContain('It comes off 1 transaction. No money moves.');
    expect(text(fixture)).not.toContain('1 transactions');
  });

  it('names the tag a refused delete was about', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(throwError(() => apiError(403, 'read-only-role')));

    await click(fixture, labelled(fixture, 'Delete Vacation'));
    await click(fixture, buttonNamed(root(fixture), /Delete tag/));

    expect(root(fixture).querySelector('[role="alert"] strong')?.textContent).toBe('Vacation');
  });
});

describe('TagsService', () => {
  let http: HttpTestingController;
  let service: TagsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(TagsService);
  });

  afterEach(() => http.verify());

  it('reads every tag in one page, the household’s ceiling', () => {
    service.list().subscribe();
    const request = http.expectOne((candidate) => candidate.url === '/api/tags');
    expect(request.request.params.get('size')).toBe('200');
    expect(request.request.params.get('page')).toBe('0');
    request.flush(page([]));
  });

  it('answers every tag, or none when they cannot be read', () => {
    const answers: (readonly Tag[])[] = [];
    service.listOrNone().subscribe((tags) => answers.push(tags));
    http.expectOne((candidate) => candidate.url === '/api/tags').flush(page([VACATION, TRIP]));
    service.listOrNone().subscribe((tags) => answers.push(tags));
    http
      .expectOne((candidate) => candidate.url === '/api/tags')
      .flush(null, { status: 404, statusText: 'Not Found' });

    expect(answers).toEqual([[VACATION, TRIP], []]);
  });

  it('renames, merges and deletes by the tag’s id, encoded', () => {
    service.rename('g/1', 'Holiday').subscribe();
    const rename = http.expectOne('/api/tags/g%2F1');
    expect(rename.request.method).toBe('PATCH');
    expect(rename.request.body).toEqual({ name: 'Holiday' });
    rename.flush(VACATION);

    service.merge('g1', 'g2').subscribe();
    const merge = http.expectOne('/api/tags/g1/merge');
    expect(merge.request.method).toBe('POST');
    expect(merge.request.body).toEqual({ intoTagId: 'g2' });
    merge.flush(TRIP);

    service.remove('g1').subscribe();
    const remove = http.expectOne('/api/tags/g1');
    expect(remove.request.method).toBe('DELETE');
    remove.flush(null);
  });
});
