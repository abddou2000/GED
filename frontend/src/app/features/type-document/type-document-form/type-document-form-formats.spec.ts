import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { TypeDocument } from '../type-document.model';
import { TypeDocumentForm } from './type-document-form';

/** Remarques MMED du 23/12/2026 : un type peut recevoir des ZIP, des images et des vidéos, rangés tels quels. */
describe('TypeDocumentForm — ZIP, images et vidéos', () => {
  let serveur: HttpTestingController;

  function ouvrir(type: Partial<TypeDocument> | null = null): ComponentFixture<TypeDocumentForm> {
    TestBed.configureTestingModule({
      imports: [TypeDocumentForm],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: { type } }, { provide: MatDialogRef, useValue: { close: () => undefined } },
      ],
    });
    serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(TypeDocumentForm);
    f.detectChanges();
    for (const r of serveur.match(req => req.url.endsWith('/for-select'))) r.flush([]);
    f.detectChanges();
    return f;
  }

  const cocher = (f: ComponentFixture<TypeDocumentForm>, ...formats: string[]) => {
    f.componentInstance.form.get('typeAutorise')!.setValue(formats);
    f.detectChanges();
  };
  const taille = (f: ComponentFixture<TypeDocumentForm>) => f.componentInstance.form.get('tailleMaxMo')!;

  it('les propose dans « Type de fichier », avec les extensions couvertes', async () => {
    const f = ouvrir();
    (f.nativeElement.querySelector('mat-select[formcontrolname=typeAutorise]') as HTMLElement).click();
    f.detectChanges();
    await f.whenStable();
    const choix = [...document.querySelectorAll('.panneau-formats mat-option')].map(o => o.textContent!.replace(/\s+/g, ' ').trim());
    expect(choix.slice(0, 6)).toEqual(['PDF', 'DOCX', 'DOC', 'XLSX', 'XLS', 'ZIP']);
    expect(choix[6]).toMatch(/^Image JPG, PNG, TIFF/);
    expect(choix[7]).toMatch(/^Vidéo MP4, MOV, AVI/);
  });

  it('cocher ZIP ou Vidéo monte la taille à 200 Mo, sauf si elle a été saisie', () => {
    const f = ouvrir();
    cocher(f, 'image');
    expect(taille(f).value).toBe(10);
    cocher(f, 'image', 'zip');
    expect(taille(f).value).toBe(200);

    TestBed.resetTestingModule();
    const g = ouvrir();
    taille(g).setValue(50);
    taille(g).markAsDirty();
    cocher(g, 'video');
    expect(taille(g).value).toBe(50);
  });

  it('dit quand le contenu ne sera pas lu, et montre les choix par leur nom', () => {
    const f = ouvrir();
    cocher(f, 'zip', 'image', 'video');
    expect(f.nativeElement.textContent).toContain('Rangés tels quels, sans lecture du contenu');
    expect(f.nativeElement.querySelector('mat-select[formcontrolname=typeAutorise]').textContent).toContain('ZIP, Image, Vidéo');
    cocher(f, 'pdf', 'image');
    expect(f.nativeElement.textContent).not.toContain('Rangés tels quels');
  });

  it('modifier un type existant ne change pas sa taille', () => {
    const f = ouvrir({ id: 't1', code: 'BID', typeDeDocument: 'Dossier concurrent', description: 'd', workspace: null,
      planIndexation: null, typeAutorise: ['zip'], tailleMaxMo: 80 });
    expect(taille(f).value).toBe(80);
    cocher(f, 'zip', 'video');
    expect(taille(f).value).toBe(80);
    f.componentInstance.submit();
    const envoi = serveur.expectOne(r => r.method === 'PUT');
    expect(envoi.request.body.typeAutorise).toEqual(['zip', 'video']);
    expect(envoi.request.body.tailleMaxMo).toBe(80);
  });
});
