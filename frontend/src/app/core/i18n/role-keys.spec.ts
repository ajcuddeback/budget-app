import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { HOUSEHOLD_ROLES } from '../auth.models';
import { I18nService } from './i18n.service';
import { ROLE_FACT_KEY, ROLE_KEY } from './role-keys';

describe('role labels', () => {
  it('show Owner, Member and Viewer for the wire values the server sends', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const i18n = TestBed.inject(I18nService);
    await i18n.use('en-US');

    expect(HOUSEHOLD_ROLES).toEqual(['OWNER', 'MEMBER', 'VIEWER']);
    expect(HOUSEHOLD_ROLES.map((role) => [role, i18n.t(ROLE_KEY[role])])).toEqual([
      ['OWNER', 'Owner'],
      ['MEMBER', 'Member'],
      ['VIEWER', 'Viewer'],
    ]);
    expect(HOUSEHOLD_ROLES.map((role) => i18n.t(ROLE_FACT_KEY[role]))).toEqual([
      'Everything, plus people.',
      'Add, change and pay.',
      'Sees it all, changes nothing.',
    ]);
  });
});
