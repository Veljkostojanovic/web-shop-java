import api from '../../../api/axiosConfig';

type OrderStatus = 'PENDING' | 'PAID' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';

export async function startCheckout(orderId: number): Promise<void> {
    const { data } = await api.post<{ orderId: number; checkoutUrl: string }>(`/v1/orders/${orderId}/checkout`);
    window.location.assign(data.checkoutUrl);
}


export async function waitUntilPaid(orderId: number, attempts = 10): Promise<OrderStatus> {
    for (let i = 0; i < attempts; i++) {
        const { data } = await api.get<{ status: OrderStatus }>(`/v1/orders/${orderId}`);
        if (data.status !== 'PENDING') return data.status;
        await new Promise((resolve) => setTimeout(resolve, 1500));
    }
    return 'PENDING';
}