declare module "react" {
  export type ReactNode = unknown;
  export function useState<T>(initial: T): [T, (next: T) => void];
}

declare module "react-router" {
  export function createBrowserRouter(routes: object[]): unknown;
  export function Outlet(): unknown;
}

declare namespace JSX {
  interface ElementChildrenAttribute { children: {} }
  interface IntrinsicElements { [name: string]: any }
}
