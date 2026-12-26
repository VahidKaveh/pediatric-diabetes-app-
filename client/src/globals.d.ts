declare module "*.css";
declare module "*.txt" {
  const value: string;
  export default value;
}
declare module "*.png" {
  const value: string;
  export default value;
}
declare module "*.json" {
  const value: unknown;
  export default value;
}
