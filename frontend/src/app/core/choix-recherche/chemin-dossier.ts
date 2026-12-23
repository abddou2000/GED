import { Component, computed, input } from '@angular/core';

const SEPARATEUR = ' › ';

/**
 * Dossier affiché dans un tableau : son nom, et dessous, en gris, où il se
 * trouve (remarque MMED du 23/12/2026). Deux dossiers « PREPARATION » de deux
 * appels d'offres ne se confondent plus.
 *
 * <p>Sans chemin connu (liste pas encore reçue, dossier hors des droits de la
 * personne), seul le nom est affiché.</p>
 */
@Component({
  selector: 'app-chemin-dossier',
  template: `<span class="nom">{{ nom() }}</span>@if (parents(); as p) {<span class="parents">{{ p }}</span>}`,
  host: { '[title]': 'chemin() || nom()' },
  styles: [`
    :host { display: inline-flex; flex-direction: column; gap: 1px; min-width: 0; line-height: 1.3; }
    .nom { overflow-wrap: anywhere; }
    .parents { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden;
               font-size: 12px; color: var(--ink-soft); }
  `],
})
export class CheminDossier {
  readonly nom = input.required<string>();
  /** Chemin complet, de l'espace au dossier : « Marchés › 2025 › Marché 12-2025 ». */
  readonly chemin = input<string | null | undefined>(null);

  /** Le chemin sans le dossier lui-même ; vide pour un espace, ou sans chemin connu. */
  protected readonly parents = computed(() => {
    const chemin = this.chemin(), fin = SEPARATEUR + this.nom();
    return chemin?.endsWith(fin) ? chemin.slice(0, -fin.length) : '';
  });
}

/** Chemins par identifiant de dossier, lus dans la liste des dossiers que la personne voit. */
export function cheminsParId(dossiers: { id: string; name: string; chemin?: string | null }[]): Map<string, string> {
  return new Map(dossiers.map(d => [d.id, d.chemin || d.name]));
}
