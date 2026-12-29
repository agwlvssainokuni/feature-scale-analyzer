import { createBrowserRouter } from "react-router";
import { Layout } from "./components/Layout";
import { CustomersPage } from "./pages/CustomersPage";
import { NotFoundPage } from "./pages/NotFoundPage";
import { OrdersPage } from "./pages/OrdersPage";
import { registerTexts } from "./lib/translate";
import { texts } from "./texts";

registerTexts(texts);

export const router = createBrowserRouter([
  {
    element: <Layout />,
    children: [
      { path: "/orders", element: <OrdersPage /> },
      { path: "/customers", element: <CustomersPage /> },
      { path: "*", element: <NotFoundPage /> },
    ],
  },
]);
