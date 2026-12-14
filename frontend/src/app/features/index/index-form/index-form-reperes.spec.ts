import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatChipInputEvent } from '@angular/material/chips';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { IndexField } from '../index.model';
import { IndexForm, REPERES_MAX } from './index-form';

/** Évolution MMED du 14/12/2026 (demande 2) : les repères d'un index, où lire sa valeur dans le document. */
describe('IndexForm — repères', () => {
  let serveur: HttpTestingController;

  function ouvrir(index: IndexField | null): ComponentFixture<IndexForm> {
    TestBed.configureTestingModule({
      imports: [IndexForm],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: MAT_DIALOG_DATA, useValue: { index } },
        { provide: MatDialogRef, useValue: { close: () => undefined } },
      ],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(IndexForm);
    f.detectChanges();
    return f;
  }

  const saisie = (valeur: string) => ({ value: valeur, chipInput: { clear: () => undefined } }) as unknown as MatChipInputEvent;

  it('ajoute les repères dans l’ordre, écarte les doublons (majuscules, accents) et les envoie', () => {
    const f = ouvrir(null);
    const c = f.componentInstance;
    c.form.patchValue({ nomIndex: 'N° de marché', code: 'IDX-NUMMAR', fieldType: 'TEXTE' });
    c.ajouterRepere(saisie('  Marché   n° '));
    c.ajouterRepere(saisie('N° de marché'));
    c.ajouterRepere(saisie('MARCHE N°'));
    c.ajouterRepere(saisie(''));
    f.detectChanges();
    const texte = (f.nativeElement as HTMLElement).textContent ?? '';
    expect(texte).toContain('Repères dans le document');
    expect(texte).toContain('La GED lit la valeur qui suit l\'un de ces repères');
    expect(c.reperes()).toEqual(['Marché n°', 'N° de marché']);

    c.submit();
    const creation = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/indices`);
    expect(creation.request.body.reperes).toEqual(['Marché n°', 'N° de marché']);
  });

  it('en modification : les repères de l’index sont affichés et retirables', () => {
    const f = ouvrir({
      id: 'i1', code: 'IDX-NUMDEC', nomIndex: 'N° de décompte', fieldType: 'NOMBRE', valeurs: null,
      valeurParDefaut: null, obligatoire: true, indexePourRecherche: true, indexDeGroupage: false,
      reperes: ['Décompte provisoire n°', 'Décompte n°'],
    });
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Décompte provisoire n°');
    f.componentInstance.retirerRepere('Décompte n°');
    f.componentInstance.submit();
    const maj = serveur.expectOne(r => r.method === 'PUT' && r.url === `${API_BASE}/indices/i1`);
    expect(maj.request.body.reperes).toEqual(['Décompte provisoire n°']);
  });

  it(`au plus ${REPERES_MAX} repères`, () => {
    const f = ouvrir(null);
    for (let i = 0; i < REPERES_MAX + 3; i++) f.componentInstance.ajouterRepere(saisie(`Repère ${i}`));
    expect(f.componentInstance.reperes().length).toBe(REPERES_MAX);
  });
});
