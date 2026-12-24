"use client";

import { DmUnreadProvider } from "@/domain/dm/DmUnreadProvider";
import { AuthProvider } from "@/global/auth/hooks/useAuth";
import { StompProvider } from "@/global/realtime/StompProvider";

import ClientLayout from "./ClientLayout";

export default function ContextLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <AuthProvider>
      <StompProvider>
        <DmUnreadProvider>
          <ClientLayout>{children}</ClientLayout>
        </DmUnreadProvider>
      </StompProvider>
    </AuthProvider>
  );
}
