/** Demande refusée : le statut HTTP et ce que l'appelant a le droit d'en savoir. */
export class Refus extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

export const text = (value, max) => (typeof value === "string" ? value.trim().slice(0, max) : "");
