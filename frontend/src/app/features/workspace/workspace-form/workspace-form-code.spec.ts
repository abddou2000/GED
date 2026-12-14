import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { AIDE_CODE_AUTOMATIQUE } from '../../../core/code-automatique';
import { WorkspaceForm } from './workspace-form';

/** Évolution du 14/12/2026 : « Créer un sous-dossier », code rempli pendant la saisie du nom. */
describe('WorkspaceForm — code rempli pendant la saisie', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('sous-dossier : le code proposé tient compte des codes déjà pris (« 2025 » → « 2025-2 »)', () => {
    TestBed.configureTestingModule({
      imports: [WorkspaceForm],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: { workspace: null, parentId: 'p1' } },
        { provide: MatDialogRef, useValue: { close: () => undefined } },
      ],
    });
    const serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(WorkspaceForm);
    f.detectChanges();
    for (const r of serveur.match(() => true)) r.flush([]); // employés, modules, dossiers
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain(AIDE_CODE_AUTOMATIQUE);

    const nom = el.querySelector('input[formcontrolname=name]') as HTMLInputElement;
    nom.value = '2025';
    nom.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(300);
    const demande = serveur.expectOne(r => r.url.endsWith('/workspaces/code-propose'));
    expect(demande.request.params.get('nom')).toBe('2025');
    expect(demande.request.params.get('parentId')).toBe('p1');
    demande.flush({ code: '2025-2' });
    f.detectChanges();
    expect((el.querySelector('input[formcontrolname=code]') as HTMLInputElement).value).toBe('2025-2');
  });
});
