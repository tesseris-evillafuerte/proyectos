declare module "../../cursor/identity.js" {
  export function requireIdentity(request: Request): Promise<
    | Response
    | {
        sub: string;
        name: string;
        email: string;
        kind: "person" | "key";
      }
  >;
  export function getIdentity(request: Request | Headers): Promise<
    | { verified: false; reason: string }
    | {
        verified: true;
        sub: string;
        name: string;
        email: string;
        kind: "person" | "key";
      }
  >;
}
