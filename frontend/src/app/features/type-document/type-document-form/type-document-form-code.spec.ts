import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { AIDE_CODE_AUTOMATIQUE } from '../../../core/code-automatique';
import { TypeDocumentForm } from './type-document-form';

/**
 * Évolution du 14/12/2026 (maquette présentée à MMED) : à la création d'un type,
 * le code se remplit pendant la saisie du libellé et reste modifiable.
 */
describe('TypeDocumentForm — code rempli pendant la saisie', () => {
  let serveur: HttpTestingController;

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function ouvrir(type: unknown = null): ComponentFixture<TypeDocumentForm> {
    TestBed.configureTestingModule({
      imports: [TypeDocumentForm],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: { type } },
        { provide: MatDialogRef, useValue: { close: () => undefined } },
      ],
    });
    serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(TypeDocumentForm);
    f.detectChanges();
    for (const r of serveur.match(req => req.url.endsWith('/for-select'))) r.flush([]);
    f.detectChanges();
    return f;
  }

  function saisir(f: ComponentFixture<TypeDocumentForm>, champ: string, valeur: string): void {
    const input = (f.nativeElement as HTMLElement).querySelector(`input[formcontrolname=${champ}]`) as HTMLInputElement;
    input.value = valeur;
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  const code = (f: ComponentFixture<TypeDocumentForm>) =>
    ((f.nativeElement as HTMLElement).querySelector('input[formcontrolname=code]') as HTMLInputElement).value;

  it('affiche le code proposé par le serveur et l\'envoie vide tant qu\'il n\'est pas modifié', () => {
    const f = ouvrir();
    expect((f.nativeElement as HTMLElement).textContent).toContain(AIDE_CODE_AUTOMATIQUE);
    saisir(f, 'typeDeDocument', 'Ordre de service');
    vi.advanceTimersByTime(300);
    const demande = serveur.expectOne(r => r.url.endsWith('/type-documents/code-propose'));
    expect(demande.request.params.get('nom')).toBe('Ordre de service');
    demande.flush({ code: 'ORDRE-DE-SERVICE' });
    f.detectChanges();
    expect(code(f)).toBe('ORDRE-DE-SERVICE');

    f.componentInstance.form.patchValue({ description: 'Ordres de service des marchés.', typeAutorise: ['pdf'] });
    f.componentInstance.submit();
    const creation = serveur.expectOne(r => r.method === 'POST');
    expect(creation.request.body.code).toBe('');
    expect(creation.request.body.typeDeDocument).toBe('Ordre de service');
  });

  it('un code modifié à la main n\'est plus remplacé et part tel quel', () => {
    const f = ouvrir();
    saisir(f, 'typeDeDocument', 'Ordre de service');
    vi.advanceTimersByTime(300);
    serveur.expectOne(r => r.url.endsWith('/code-propose')).flush({ code: 'ORDRE-DE-SERVICE' });
    saisir(f, 'code', 'OS');
    saisir(f, 'typeDeDocument', 'Ordre de service n° 2');
    vi.advanceTimersByTime(300);
    serveur.expectNone(r => r.url.endsWith('/code-propose'));
    expect(code(f)).toBe('OS');

    f.componentInstance.form.patchValue({ description: 'Ordres de service.', typeAutorise: ['pdf'] });
    f.componentInstance.submit();
    expect(serveur.expectOne(r => r.method === 'POST').request.body.code).toBe('OS');
  });

  it('en modification, le code n\'est pas recalculé', () => {
    const f = ouvrir({
      id: 't1', code: 'TD-DEC', typeDeDocument: 'Décompte', description: 'Décomptes.', typeAutorise: ['pdf'],
      tailleMaxMo: 10, workspace: null, planIndexation: null,
    });
    saisir(f, 'typeDeDocument', 'Décompte provisoire');
    vi.advanceTimersByTime(300);
    serveur.expectNone(r => r.url.endsWith('/code-propose'));
    expect(code(f)).toBe('TD-DEC');
    expect((f.nativeElement as HTMLElement).textContent).toContain('Vide : le code actuel est gardé');
  });
});
