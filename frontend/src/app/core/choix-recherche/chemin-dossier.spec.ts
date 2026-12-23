import { TestBed } from '@angular/core/testing';
import { CheminDossier, cheminsParId } from './chemin-dossier';

describe('CheminDossier', () => {
  function afficher(nom: string, chemin?: string | null): HTMLElement {
    const f = TestBed.createComponent(CheminDossier);
    f.componentRef.setInput('nom', nom);
    f.componentRef.setInput('chemin', chemin);
    f.detectChanges();
    return f.nativeElement;
  }

  it('affiche le nom, puis où se trouve le dossier', () => {
    const e = afficher('PREPARATION', "Appels d'offres › 2025 › AO 02-2025 › PREPARATION");
    expect(e.querySelector('.nom')?.textContent).toBe('PREPARATION');
    expect(e.querySelector('.parents')?.textContent).toBe("Appels d'offres › 2025 › AO 02-2025");
    expect(e.title).toBe("Appels d'offres › 2025 › AO 02-2025 › PREPARATION");
  });

  it('ne répète rien pour un espace, et garde le nom seul sans chemin connu', () => {
    expect(afficher('Marchés', 'Marchés').querySelector('.parents')).toBeNull();
    const e = afficher('Marchés', undefined);
    expect(e.textContent).toBe('Marchés');
    expect(e.title).toBe('Marchés');
  });

  it('range les chemins par identifiant ; à défaut de chemin, le nom', () => {
    const m = cheminsParId([{ id: 'a', name: '2025', chemin: 'Marchés › 2025' }, { id: 'b', name: 'Achats' }]);
    expect([m.get('a'), m.get('b'), m.get('c')]).toEqual(['Marchés › 2025', 'Achats', undefined]);
  });
});
